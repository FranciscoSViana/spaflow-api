package com.spaflow.shared.security;

import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PermissionRevocationIntegrationTest {

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String SERVICE_READ =
            "tenant.services.read";

    private static final String FINANCE_MANAGE =
            "tenant.finance.manage";

    private static final String PLATFORM_READ =
            "platform.tenants.read";

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_revocation_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void configureDatabase(
            DynamicPropertyRegistry registry
    ) {
        registry.add(
                "spring.datasource.url",
                postgres::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                postgres::getUsername
        );

        registry.add(
                "spring.datasource.password",
                postgres::getPassword
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PermissionAuthorizationService authorization;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate transactions;

    private UUID tenantA;
    private UUID tenantB;
    private UUID userId;
    private UUID grantorId;
    private UUID roleId;

    @BeforeEach
    void setUp() {

        transactions = new TransactionTemplate(
                transactionManager
        );

        transactions.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        grantorId = UUID.randomUUID();
        roleId = UUID.randomUUID();

        committed(() -> {

            createTenant(tenantA);
            createTenant(tenantB);

            createUser(userId);
            createUser(grantorId);

            createPlatformMembership(
                    grantorId,
                    "PLATFORM_OWNER"
            );
        });
    }

    // =====================================================
    // 1. REVOGACAO DE USUARIO E TENANT
    // =====================================================

    @Test
    void shouldRejectDisabledUserAfterCommittedMutation() {

        prepareTenantStaff();

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateUserStatus("DISABLED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectBlockedUserAfterCommittedMutation() {

        prepareTenantStaff();

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateUserStatus("BLOCKED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSuspendedTenantAfterCommittedMutation() {

        prepareTenantStaff();

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateTenantStatus(
                        tenantA,
                        "SUSPENDED"
                )
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSuspendedMembershipAfterCommit() {

        prepareTenantStaff();

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() -> {

            int affected = jdbc.update(
                    """
                            UPDATE tenant_memberships
                            SET status = 'SUSPENDED'
                            WHERE tenant_id = ?
                              AND user_id = ?
                            """,
                    tenantA,
                    userId
            );

            assertEquals(1, affected);
        });

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectRemovedRoleAssignmentAfterCommit() {

        prepareTenantStaff();

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() -> {

            int affected = jdbc.update(
                    """
                            DELETE FROM tenant_access_assignments
                            WHERE tenant_id = ?
                              AND user_id = ?
                              AND role_id = ?
                            """,
                    tenantA,
                    userId,
                    roleId
            );

            assertEquals(1, affected);
        });

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectRemovedIndividualPermissionAfterCommit() {

        prepareTenantStaff();

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        FINANCE_MANAGE,
                        "ALLOW"
                )
        );

        var authentication =
                authentication(userId, tenantA, "TENANT_STAFF");

        assertAllowed(
                authentication,
                FINANCE_MANAGE,
                tenantA
        );

        committed(() ->
                removeOverride(
                        userId,
                        tenantA,
                        FINANCE_MANAGE
                )
        );

        assertDenied(
                authentication,
                FINANCE_MANAGE,
                tenantA
        );

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    // =====================================================
    // 2. PROPRIETARIO DA PLATAFORMA
    // =====================================================

    @Test
    void shouldAllowPlatformOwnerAcrossOperationalTenants() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantB
        );

        assertAllowed(
                authentication,
                PLATFORM_READ,
                null
        );
    }

    @Test
    void shouldRejectRevokedPlatformOwnerAfterCommit() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertAllowed(
                authentication,
                PLATFORM_READ,
                null
        );

        committed(() ->
                updatePlatformMembershipStatus("REVOKED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertDenied(
                authentication,
                PLATFORM_READ,
                null
        );
    }

    @Test
    void shouldRejectSuspendedPlatformOwnerAfterCommit() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updatePlatformMembershipStatus("SUSPENDED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectPlatformOwnerForSuspendedTenant() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateTenantStatus(
                        tenantA,
                        "SUSPENDED"
                )
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantB
        );
    }

    @Test
    void shouldRejectDisabledPlatformOwnerAfterCommit() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertAllowed(
                authentication,
                PLATFORM_READ,
                null
        );

        committed(() ->
                updateUserStatus("DISABLED")
        );

        assertDenied(
                authentication,
                PLATFORM_READ,
                null
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectUnknownPermissionEvenForPlatformOwner() {

        preparePlatformOwner();

        var authentication =
                authentication(userId, null, "PLATFORM_OWNER");

        assertDenied(
                authentication,
                "tenant.nonexistent.permission",
                tenantA
        );

        assertDenied(
                authentication,
                "platform.nonexistent.permission",
                null
        );
    }

    // =====================================================
    // 3. SUPORTE TEMPORARIO
    // =====================================================

    @Test
    void shouldAllowSupportWithActiveGrantAndPermission() {

        prepareSupport(BOOKING_READ);

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportGrantWithoutIndividualPermission() {

        prepareSupport(SERVICE_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                SERVICE_READ,
                tenantA
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportPermissionWithoutActiveGrant() {

        committed(() -> {

            createPlatformMembership(
                    userId,
                    "PLATFORM_SUPPORT"
            );

            createOverride(
                    userId,
                    tenantA,
                    BOOKING_READ,
                    "ALLOW"
            );
        });

        var authentication = supportAuthentication();

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportAfterGrantRevocation() {

        UUID grantId = prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() -> {

            int affected = jdbc.update(
                    """
                            UPDATE access_support_grants
                            SET revoked_at = now()
                            WHERE id = ?
                              AND user_id = ?
                              AND tenant_id = ?
                              AND revoked_at IS NULL
                            """,
                    grantId,
                    userId,
                    tenantA
            );

            assertEquals(1, affected);
        });

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertGrantPermissionPreserved(
                grantId,
                BOOKING_READ
        );
    }

    @Test
    void shouldRejectSupportAfterGrantExpiration() {

        UUID grantId = prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() -> {

            int affected = jdbc.update(
                    """
                            UPDATE access_support_grants
                            SET created_at = now() - interval '2 hours',
                                expires_at = now() - interval '1 hour'
                            WHERE id = ?
                              AND user_id = ?
                              AND tenant_id = ?
                            """,
                    grantId,
                    userId,
                    tenantA
            );

            assertEquals(1, affected);
        });

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertGrantPermissionPreserved(
                grantId,
                BOOKING_READ
        );
    }

    @Test
    void shouldRejectSupportAfterPlatformMembershipRevocation() {

        prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updatePlatformMembershipStatus("REVOKED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportGrantFromAnotherTenant() {

        prepareSupport(BOOKING_READ);

        committed(() ->
                createOverride(
                        userId,
                        tenantB,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantB
        );
    }

    @Test
    void shouldRejectSupportWhenIndividualPermissionIsDenied() {

        prepareSupport(BOOKING_READ);

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() -> {

            int affected = jdbc.update(
                    """
                            UPDATE access_user_overrides
                            SET effect = 'DENY'
                            WHERE user_id = ?
                              AND tenant_id = ?
                              AND permission_code = ?
                            """,
                    userId,
                    tenantA,
                    BOOKING_READ
            );

            assertEquals(1, affected);
        });

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportForSuspendedTenant() {

        prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateTenantStatus(
                        tenantA,
                        "SUSPENDED"
                )
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportForDisabledUser() {

        prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                updateUserStatus("DISABLED")
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    // =====================================================
    // 4. REGRESSAO DO MODELO GRANULAR
    // =====================================================

    @Test
    void shouldAllowExplicitSupportPermissionWithoutAllowOverride() {

        prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertDenied(
                authentication,
                SERVICE_READ,
                tenantA
        );

        assertDenied(
                authentication,
                FINANCE_MANAGE,
                tenantA
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantB
        );
    }

    @Test
    void shouldNotExpandSupportGrantAfterAllowOverrideCommit() {

        prepareSupport(SERVICE_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                SERVICE_READ,
                tenantA
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertAllowed(
                authentication,
                SERVICE_READ,
                tenantA
        );
    }

    @Test
    void shouldPreserveExplicitSupportPermissionAfterAllowRemoval() {

        UUID grantId = prepareSupport(BOOKING_READ);

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                removeOverride(
                        userId,
                        tenantA,
                        BOOKING_READ
                )
        );

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertGrantPermissionPreserved(
                grantId,
                BOOKING_READ
        );
    }

    @Test
    void shouldRestoreExplicitSupportPermissionAfterDenyRemoval() {

        UUID grantId = prepareSupport(BOOKING_READ);

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "DENY"
                )
        );

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );

        committed(() ->
                removeOverride(
                        userId,
                        tenantA,
                        BOOKING_READ
                )
        );

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertDenied(
                authentication,
                SERVICE_READ,
                tenantA
        );

        assertGrantPermissionPreserved(
                grantId,
                BOOKING_READ
        );
    }

    @Test
    void shouldRejectSupportAfterCatalogPermissionDisabled() {

        UUID grantId = prepareSupport(
                BOOKING_READ,
                SERVICE_READ
        );

        var authentication = supportAuthentication();

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );

        assertAllowed(
                authentication,
                SERVICE_READ,
                tenantA
        );

        try {

            committed(() ->
                    updateAllowedPermissionStatus(
                            BOOKING_READ,
                            false
                    )
            );

            assertDenied(
                    authentication,
                    BOOKING_READ,
                    tenantA
            );

            assertAllowed(
                    authentication,
                    SERVICE_READ,
                    tenantA
            );

            assertGrantPermissionPreserved(
                    grantId,
                    BOOKING_READ
            );

            assertGrantPermissionPreserved(
                    grantId,
                    SERVICE_READ
            );

        } finally {

            committed(() ->
                    updateAllowedPermissionStatus(
                            BOOKING_READ,
                            true
                    )
            );
        }
    }

    // =====================================================
    // 5. PREPARACAO DE CENARIOS
    // =====================================================

    private void prepareTenantStaff() {

        committed(() -> {

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO tenant_memberships (
                                        tenant_id,
                                        user_id,
                                        role,
                                        status
                                    )
                                    VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                                    """,
                            tenantA,
                            userId
                    )
            );

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO access_roles (
                                        id,
                                        tenant_id,
                                        code,
                                        display_name,
                                        system_role,
                                        protected_role
                                    )
                                    VALUES (
                                        ?, ?,
                                        'TENANT_STAFF',
                                        'TENANT_STAFF',
                                        TRUE,
                                        TRUE
                                    )
                                    """,
                            roleId,
                            tenantA
                    )
            );

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO access_role_permissions (
                                        role_id,
                                        permission_code
                                    )
                                    VALUES (?, ?)
                                    """,
                            roleId,
                            BOOKING_READ
                    )
            );

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO tenant_access_assignments (
                                        tenant_id,
                                        user_id,
                                        role_id
                                    )
                                    VALUES (?, ?, ?)
                                    """,
                            tenantA,
                            userId,
                            roleId
                    )
            );
        });
    }

    private void preparePlatformOwner() {

        committed(() ->
                createPlatformMembership(
                        userId,
                        "PLATFORM_OWNER"
                )
        );
    }

    private UUID prepareSupport(
            String... permissionCodes
    ) {

        assertNotNull(permissionCodes);

        assertTrue(
                permissionCodes.length > 0,
                "A support grant must contain permissions"
        );

        List<String> permissions =
                List.of(permissionCodes);

        assertEquals(
                permissions.size(),
                permissions.stream()
                        .distinct()
                        .count(),
                "Duplicate support permissions"
        );

        UUID grantId = UUID.randomUUID();

        committed(() -> {

            createPlatformMembership(
                    userId,
                    "PLATFORM_SUPPORT"
            );

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    INSERT INTO access_support_grants (
                                        id,
                                        user_id,
                                        tenant_id,
                                        granted_by,
                                        reason,
                                        expires_at
                                    )
                                    VALUES (
                                        ?, ?, ?, ?,
                                        'Homologacao de seguranca',
                                        now() + interval '1 hour'
                                    )
                                    """,
                            grantId,
                            userId,
                            tenantA,
                            grantorId
                    )
            );

            for (String permission : permissions) {

                assertEquals(
                        1,
                        jdbc.update(
                                """
                                        INSERT INTO access_support_grant_permissions (
                                            grant_id,
                                            permission_code
                                        )
                                        VALUES (?, ?)
                                        """,
                                grantId,
                                permission
                        )
                );
            }
        });

        Long persistedPermissions = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grant_permissions
                        WHERE grant_id = ?
                        """,
                Long.class,
                grantId
        );

        assertNotNull(persistedPermissions);

        assertEquals(
                (long) permissions.size(),
                persistedPermissions.longValue()
        );

        return grantId;
    }

    // =====================================================
    // 6. FIXTURES
    // =====================================================

    private void createTenant(UUID id) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO tenants (
                                    id,
                                    name,
                                    slug,
                                    status,
                                    timezone
                                )
                                VALUES (
                                    ?, ?, ?,
                                    'ACTIVE',
                                    'America/Sao_Paulo'
                                )
                                """,
                        id,
                        "Spa " + id,
                        "revocation-" + id
                )
        );
    }

    private void createUser(UUID id) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO users (
                                    id,
                                    email,
                                    password_hash,
                                    full_name,
                                    status,
                                    email_verified_at
                                )
                                VALUES (?, ?, ?, ?, 'ACTIVE', now())
                                """,
                        id,
                        "revocation-" + id + "@spaflow.test",
                        "hash-ficticio-apenas-para-teste",
                        "Usuario de seguranca"
                )
        );
    }

    private void createPlatformMembership(
            UUID targetUser,
            String roleCode
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO platform_access_memberships (
                                    user_id,
                                    role_id,
                                    status
                                )
                                SELECT ?, id, 'ACTIVE'
                                FROM access_roles
                                WHERE tenant_id IS NULL
                                  AND code = ?
                                """,
                        targetUser,
                        roleCode
                )
        );
    }

    private void createOverride(
            UUID targetUser,
            UUID targetTenant,
            String permission,
            String effect
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO access_user_overrides (
                                    user_id,
                                    tenant_id,
                                    permission_code,
                                    effect,
                                    granted_by
                                )
                                VALUES (?, ?, ?, ?, ?)
                                """,
                        targetUser,
                        targetTenant,
                        permission,
                        effect,
                        grantorId
                )
        );
    }

    // =====================================================
    // 7. MUTACOES
    // =====================================================

    private void removeOverride(
            UUID targetUser,
            UUID targetTenant,
            String permission
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                DELETE FROM access_user_overrides
                                WHERE user_id = ?
                                  AND tenant_id = ?
                                  AND permission_code = ?
                                """,
                        targetUser,
                        targetTenant,
                        permission
                )
        );
    }

    private void updateUserStatus(String status) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE users
                                SET status = ?
                                WHERE id = ?
                                """,
                        status,
                        userId
                )
        );
    }

    private void updateTenantStatus(
            UUID targetTenant,
            String status
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE tenants
                                SET status = ?
                                WHERE id = ?
                                """,
                        status,
                        targetTenant
                )
        );
    }

    private void updatePlatformMembershipStatus(
            String status
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE platform_access_memberships
                                SET status = ?,
                                    updated_at = now()
                                WHERE user_id = ?
                                """,
                        status,
                        userId
                )
        );
    }

    private void updateAllowedPermissionStatus(
            String permission,
            boolean enabled
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_allowed_permissions
                                SET enabled = ?
                                WHERE permission_code = ?
                                """,
                        enabled,
                        permission
                )
        );
    }

    // =====================================================
    // 8. TRANSACOES E ASSERTIONS
    // =====================================================

    private void committed(Runnable operation) {

        transactions.executeWithoutResult(
                transaction -> operation.run()
        );
    }

    private void assertGrantPermissionPreserved(
            UUID grantId,
            String permission
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grant_permissions gp
                        INNER JOIN access_support_grants g
                            ON g.id = gp.grant_id
                        WHERE gp.grant_id = ?
                          AND gp.permission_code = ?
                          AND g.user_id = ?
                          AND g.tenant_id = ?
                        """,
                Long.class,
                grantId,
                permission,
                userId,
                tenantA
        );

        assertNotNull(count);

        assertEquals(
                1L,
                count.longValue(),
                "Historical support permission must be preserved"
        );
    }

    private void assertAllowed(
            JwtAuthenticationToken authentication,
            String permission,
            UUID tenantId
    ) {

        assertTrue(
                authorization.can(
                        authentication,
                        permission,
                        tenantId
                ),
                () -> "Expected allowed: "
                        + permission
                        + ", tenant="
                        + tenantId
        );
    }

    private void assertDenied(
            JwtAuthenticationToken authentication,
            String permission,
            UUID tenantId
    ) {

        assertFalse(
                authorization.can(
                        authentication,
                        permission,
                        tenantId
                ),
                () -> "Expected denied: "
                        + permission
                        + ", tenant="
                        + tenantId
        );
    }

    // =====================================================
    // 9. AUTENTICACAO
    // =====================================================

    private JwtAuthenticationToken supportAuthentication() {

        return authentication(
                userId,
                null,
                "PLATFORM_SUPPORT"
        );
    }

    private JwtAuthenticationToken authentication(
            UUID targetUser,
            UUID targetTenant,
            String role
    ) {

        Instant now = Instant.now();

        Map<String, Object> claims = new HashMap<>();

        claims.put("sub", targetUser.toString());
        claims.put("role", role);

        if (targetTenant != null) {

            claims.put("context", "TENANT");
            claims.put("tenant_id", targetTenant.toString());

        } else {

            claims.put("context", "PLATFORM");
        }

        Jwt jwt = new Jwt(
                "integration-test-token",
                now,
                now.plusSeconds(3600),
                Map.of("alg", "none"),
                claims
        );

        return new JwtAuthenticationToken(
                jwt,
                List.of(
                        new SimpleGrantedAuthority("ROLE_" + role)
                )
        );
    }
}
