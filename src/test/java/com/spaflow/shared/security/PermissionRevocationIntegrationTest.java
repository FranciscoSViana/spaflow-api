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

        committed(() -> {

            int affected = jdbc.update(
                    """
                            DELETE FROM access_user_overrides
                            WHERE user_id = ?
                              AND tenant_id = ?
                              AND permission_code = ?
                            """,
                    userId,
                    tenantA,
                    FINANCE_MANAGE
            );

            assertEquals(1, affected);
        });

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

        prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

        assertAllowed(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportGrantWithoutIndividualPermission() {

        prepareSupport(false);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

        assertDenied(
                authentication,
                BOOKING_READ,
                tenantA
        );
    }

    @Test
    void shouldRejectSupportAfterGrantRevocation() {

        UUID grantId = prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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
    }

    @Test
    void shouldRejectSupportAfterGrantExpiration() {

        UUID grantId = prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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
    }

    @Test
    void shouldRejectSupportAfterPlatformMembershipRevocation() {

        prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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

        prepareSupport(true);

        committed(() ->
                createOverride(
                        userId,
                        tenantB,
                        BOOKING_READ,
                        "ALLOW"
                )
        );

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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

        prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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

        prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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

        prepareSupport(true);

        var authentication =
                authentication(userId, null, "PLATFORM_SUPPORT");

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
    // 4. PREPARACAO DE CENARIOS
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
            boolean includePermission
    ) {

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

            if (includePermission) {

                createOverride(
                        userId,
                        tenantA,
                        BOOKING_READ,
                        "ALLOW"
                );
            }
        });

        return grantId;
    }

    // =====================================================
    // 5. FIXTURES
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
    // 6. MUTACOES
    // =====================================================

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

    // =====================================================
    // 7. TRANSACOES E ASSERTIONS
    // =====================================================

    private void committed(Runnable operation) {

        transactions.executeWithoutResult(
                transaction -> operation.run()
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
    // 8. AUTENTICACAO
    // =====================================================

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
