package com.spaflow.shared.security;

import com.spaflow.shared.support.TestJwtKeys;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Transactional
@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PermissionAuthorizationHardeningIntegrationTest {

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_auth_hardening_test")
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

    @PersistenceContext
    private EntityManager entityManager;

    private UUID tenantA;
    private UUID tenantB;
    private UUID userId;
    private UUID roleId;

    @BeforeEach
    void setUp() {

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        roleId = UUID.randomUUID();

        createTenant(tenantA, "Spa A");
        createTenant(tenantB, "Spa B");

        createUser(userId);

        createMembership(
                tenantA,
                userId,
                "TENANT_STAFF"
        );

        createRole();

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
        );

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
        );
    }

    // =====================================================
    // 1. ESTADO DO USUÁRIO
    // =====================================================

    @Test
    void shouldRejectUnknownUser() {

        assertFalse(
                authorization.can(
                        authentication(
                                UUID.randomUUID(),
                                tenantA
                        ),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectDisabledUserWithPreviouslyIssuedJwt() {

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        updateUserStatus("DISABLED");

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectBlockedUserWithPreviouslyIssuedJwt() {

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        updateUserStatus("BLOCKED");

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // =====================================================
    // 2. ESTADO DO ESTABELECIMENTO
    // =====================================================

    @Test
    void shouldRejectUnknownTenant() {

        UUID unknownTenant = UUID.randomUUID();

        assertFalse(
                authorization.can(
                        authentication(
                                userId,
                                unknownTenant
                        ),
                        BOOKING_READ,
                        unknownTenant
                )
        );
    }

    @Test
    void shouldRejectSuspendedTenantWithPreviouslyIssuedJwt() {

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        updateTenantStatus("SUSPENDED");

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectCancelledTenant() {

        updateTenantStatus("CANCELLED");

        assertFalse(
                authorization.can(
                        authentication(userId, tenantA),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldAllowEligibleMembershipInTrialTenant() {

        updateTenantStatus("TRIAL");

        assertTrue(
                authorization.can(
                        authentication(userId, tenantA),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // =====================================================
    // 3. AUTENTICAÇÃO E CLAIMS
    // =====================================================

    @Test
    void shouldRejectNullAuthentication() {

        assertFalse(
                authorization.can(
                        null,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectUnauthenticatedJwt() {

        var authentication =
                authentication(userId, tenantA);

        authentication.setAuthenticated(false);

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectMalformedSubject() {

        var authentication = authentication(
                "invalid-user-id",
                tenantA.toString()
        );

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectMissingTenantClaimForNormalMembership() {

        var authentication = authentication(
                userId.toString(),
                null
        );

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // =====================================================
    // 4. PERMISSÕES INDIVIDUAIS E REVOGAÇÃO
    // =====================================================

    @Test
    void shouldAllowIndividualPermissionWithoutRoleGrant() {

        removeRolePermission();

        var authentication =
                authentication(userId, tenantA);

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        createOverride(
                tenantA,
                "ALLOW"
        );

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectIndividualAllowWhenMembershipIsSuspended() {

        removeRolePermission();

        createOverride(
                tenantA,
                "ALLOW"
        );

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        updateMembershipStatus("SUSPENDED");

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectPermissionAfterRoleGrantIsRemoved() {

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        removeRolePermission();

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectPermissionAfterIndividualAllowIsRemoved() {

        removeRolePermission();

        createOverride(
                tenantA,
                "ALLOW"
        );

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        entityManager.flush();

        int affected = jdbc.update(
                """
                        DELETE FROM access_user_overrides
                        WHERE user_id = ?
                          AND tenant_id = ?
                          AND permission_code = ?
                        """,
                userId,
                tenantA,
                BOOKING_READ
        );

        assertEquals(1, affected);

        entityManager.clear();

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldNotAllowOverrideFromAnotherTenant() {

        removeRolePermission();

        createMembership(
                tenantB,
                userId,
                "TENANT_STAFF"
        );

        createOverride(
                tenantB,
                "ALLOW"
        );

        assertTrue(
                authorization.can(
                        authentication(userId, tenantB),
                        BOOKING_READ,
                        tenantB
                )
        );

        assertFalse(
                authorization.can(
                        authentication(userId, tenantA),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // =====================================================
    // 5. PROPRIETÁRIO DO ESTABELECIMENTO
    // =====================================================

    @Test
    void shouldAllowTenantOwnerWithoutExplicitRoleGrant() {

        promoteToTenantOwner();

        removeRolePermission();

        assertTrue(
                authorization.can(
                        authentication(userId, tenantA),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectTenantOwnerAccessToAnotherTenant() {

        promoteToTenantOwner();

        assertFalse(
                authorization.can(
                        authentication(userId, tenantA),
                        BOOKING_READ,
                        tenantB
                )
        );

        assertFalse(
                authorization.can(
                        authentication(userId, tenantB),
                        BOOKING_READ,
                        tenantB
                )
        );
    }

    @Test
    void shouldRejectTenantOwnerWhenTenantIsSuspended() {

        promoteToTenantOwner();

        var authentication =
                authentication(userId, tenantA);

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        updateTenantStatus("SUSPENDED");

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // =====================================================
    // 6. FIXTURES
    // =====================================================

    private void createTenant(
            UUID tenantId,
            String name
    ) {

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
                            ?, ?, ?, 'ACTIVE', 'America/Sao_Paulo'
                        )
                        """,
                tenantId,
                name,
                "hardening-" + tenantId
        );
    }

    private void createUser(UUID id) {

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
                "hardening-" + id + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Usuário de segurança"
        );
    }

    private void createMembership(
            UUID tenantId,
            UUID id,
            String role
    ) {

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                id,
                role
        );
    }

    private void createRole() {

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
                        VALUES (?, ?, ?, ?, TRUE, TRUE)
                        """,
                roleId,
                tenantA,
                "TENANT_STAFF",
                "TENANT_STAFF"
        );
    }

    // =====================================================
    // 7. MUTAÇÕES COM SINCRONIZAÇÃO JPA
    // =====================================================

    private void updateUserStatus(String status) {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        UPDATE users
                        SET status = ?
                        WHERE id = ?
                        """,
                status,
                userId
        );

        assertEquals(
                1,
                affected,
                "Apenas o usuário de teste deve ser atualizado."
        );

        entityManager.clear();

        String persistedStatus = jdbc.queryForObject(
                """
                        SELECT status
                        FROM users
                        WHERE id = ?
                        """,
                String.class,
                userId
        );

        assertEquals(status, persistedStatus);
    }

    private void updateTenantStatus(String status) {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        UPDATE tenants
                        SET status = ?
                        WHERE id = ?
                        """,
                status,
                tenantA
        );

        assertEquals(
                1,
                affected,
                "Apenas o tenant de teste deve ser atualizado."
        );

        entityManager.clear();

        String persistedStatus = jdbc.queryForObject(
                """
                        SELECT status
                        FROM tenants
                        WHERE id = ?
                        """,
                String.class,
                tenantA
        );

        assertEquals(status, persistedStatus);
    }

    private void updateMembershipStatus(String status) {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = ?
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                status,
                tenantA,
                userId
        );

        assertEquals(1, affected);

        entityManager.clear();
    }

    private void promoteToTenantOwner() {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET role = 'TENANT_OWNER'
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                tenantA,
                userId
        );

        assertEquals(1, affected);

        entityManager.clear();
    }

    private void removeRolePermission() {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        DELETE FROM access_role_permissions
                        WHERE role_id = ?
                          AND permission_code = ?
                        """,
                roleId,
                BOOKING_READ
        );

        assertEquals(1, affected);

        entityManager.clear();
    }

    private void createOverride(
            UUID tenantId,
            String effect
    ) {

        entityManager.flush();

        int affected = jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                userId,
                tenantId,
                BOOKING_READ,
                effect
        );

        assertEquals(1, affected);

        entityManager.clear();
    }

    // =====================================================
    // 8. AUTENTICAÇÃO
    // =====================================================

    private JwtAuthenticationToken authentication(
            UUID id,
            UUID tenantId
    ) {

        return authentication(
                id.toString(),
                tenantId.toString()
        );
    }

    private JwtAuthenticationToken authentication(
            String subject,
            String tenantClaim
    ) {

        Instant now = Instant.now();

        String role = "TENANT_STAFF";

        if (userId.toString().equals(subject)
                && tenantA.toString().equals(tenantClaim)) {

            List<String> roles = jdbc.queryForList(
                    """
                            SELECT role
                            FROM tenant_memberships
                            WHERE tenant_id = ?
                              AND user_id = ?
                            """,
                    String.class,
                    tenantA,
                    userId
            );

            if (roles.size() == 1) {
                role = roles.getFirst();
            }
        }

        Map<String, Object> claims = new HashMap<>();

        claims.put("sub", subject);
        claims.put("context", "TENANT");
        claims.put("role", role);

        if (tenantClaim != null) {
            claims.put("tenant_id", tenantClaim);
        }

        Jwt jwt = new Jwt(
                "integration-test-token",
                now,
                now.plusSeconds(3600),
                Map.of("alg", "RS256"),
                claims
        );

        return new JwtAuthenticationToken(
                jwt,
                List.of()
        );
    }
}
