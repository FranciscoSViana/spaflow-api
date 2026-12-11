package com.spaflow.shared.security;

import com.spaflow.shared.support.TestJwtKeys;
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
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Transactional
@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PermissionAuthorizationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_rbac_test")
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

    private UUID tenantA;
    private UUID tenantB;
    private UUID managerId;
    private UUID staffId;
    private UUID managerRoleId;
    private UUID staffRoleId;

    @BeforeEach
    void setUp() {
        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();
        managerId = UUID.randomUUID();
        staffId = UUID.randomUUID();
        managerRoleId = UUID.randomUUID();
        staffRoleId = UUID.randomUUID();

        createTenant(tenantA, "Spa A");
        createTenant(tenantB, "Spa B");

        createUser(managerId, "Gerente");
        createUser(staffId, "Colaborador");

        createMembership(tenantA, managerId);
        createMembership(tenantA, staffId);

        createRole(
                managerRoleId,
                tenantA,
                "TENANT_MANAGER"
        );

        createRole(
                staffRoleId,
                tenantA,
                "TENANT_STAFF"
        );

        grant(
                managerRoleId,
                "tenant.bookings.read"
        );

        grant(
                staffRoleId,
                "tenant.bookings.read"
        );

        assign(
                tenantA,
                managerId,
                managerRoleId
        );

        assign(
                tenantA,
                staffId,
                staffRoleId
        );
    }

    @Test
    void managerShouldReadBookingsFromOwnTenant() {
        assertTrue(
                authorization.can(
                        authentication(managerId, tenantA),
                        "tenant.bookings.read",
                        tenantA
                )
        );
    }

    @Test
    void managerShouldNotReadBookingsFromAnotherTenant() {
        assertFalse(
                authorization.can(
                        authentication(managerId, tenantA),
                        "tenant.bookings.read",
                        tenantB
                )
        );
    }

    @Test
    void staffShouldNotManageFinances() {
        assertFalse(
                authorization.can(
                        authentication(staffId, tenantA),
                        "tenant.finance.manage",
                        tenantA
                )
        );
    }

    @Test
    void jwtWithDifferentTenantShouldBeRejected() {
        assertFalse(
                authorization.can(
                        authentication(managerId, tenantB),
                        "tenant.bookings.read",
                        tenantA
                )
        );
    }

    @Test
    void individualDenyShouldOverrideRolePermission() {
        jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, 'DENY')
                        """,
                managerId,
                tenantA,
                "tenant.bookings.read"
        );

        assertFalse(
                authorization.can(
                        authentication(managerId, tenantA),
                        "tenant.bookings.read",
                        tenantA
                )
        );
    }

    @Test
    void inactiveMembershipShouldBeRejected() {

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                tenantA,
                managerId
        );

        assertFalse(
                authorization.can(
                        authentication(managerId, tenantA),
                        "tenant.bookings.read",
                        tenantA
                )
        );
    }

    @Test
    void unknownPermissionShouldBeRejected() {
        assertFalse(
                authorization.can(
                        authentication(managerId, tenantA),
                        "tenant.unknown.permission",
                        tenantA
                )
        );
    }

    private void createTenant(
            UUID tenantId,
            String name
    ) {
        jdbc.update(
                """
                        INSERT INTO tenants (
                            id, name, slug, status, timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', 'America/Sao_Paulo')
                        """,
                tenantId,
                name,
                "test-" + tenantId
        );
    }

    private void createUser(
            UUID userId,
            String name
    ) {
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
                userId,
                "test-" + userId + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                name
        );
    }

    private void createMembership(
            UUID tenantId,
            UUID userId
    ) {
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
                tenantId,
                userId
        );
    }

    private void createRole(
            UUID roleId,
            UUID tenantId,
            String code
    ) {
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
                tenantId,
                code,
                code
        );
    }

    private void grant(
            UUID roleId,
            String permission
    ) {
        jdbc.update(
                """
                        INSERT INTO access_role_permissions (
                            role_id,
                            permission_code
                        )
                        VALUES (?, ?)
                        """,
                roleId,
                permission
        );
    }

    private void assign(
            UUID tenantId,
            UUID userId,
            UUID roleId
    ) {
        jdbc.update(
                """
                        INSERT INTO tenant_access_assignments (
                            tenant_id,
                            user_id,
                            role_id
                        )
                        VALUES (?, ?, ?)
                        """,
                tenantId,
                userId,
                roleId
        );
    }

    private JwtAuthenticationToken authentication(
            UUID userId,
            UUID tenantId
    ) {

        Instant now = Instant.now();

        Jwt jwt = new Jwt(
                "integration-test-token",
                now,
                now.plusSeconds(3600),
                java.util.Map.of("alg", "RS256"),
                java.util.Map.of(
                        "sub", userId.toString(),
                        "tenant_id", tenantId.toString(),
                        "context", "TENANT",
                        "role", "TENANT_STAFF"
                )
        );

        return new JwtAuthenticationToken(
                jwt,
                List.of()
        );
    }
}
