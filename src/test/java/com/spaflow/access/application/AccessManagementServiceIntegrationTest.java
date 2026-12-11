package com.spaflow.access.application;

import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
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
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class AccessManagementServiceIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_access_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void configureDatabase(
            DynamicPropertyRegistry registry
    ) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private AccessManagementService accessManagement;

    private UUID tenantA;
    private UUID tenantB;

    private UUID ownerA;
    private UUID staffA;
    private UUID ownerB;

    private UUID managerRoleA;
    private UUID staffRoleA;
    private UUID managerRoleB;

    @BeforeEach
    void setUp() {
        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();

        ownerA = UUID.randomUUID();
        staffA = UUID.randomUUID();
        ownerB = UUID.randomUUID();

        managerRoleA = UUID.randomUUID();
        staffRoleA = UUID.randomUUID();
        managerRoleB = UUID.randomUUID();

        createTenant(tenantA);
        createTenant(tenantB);

        createUser(ownerA);
        createUser(staffA);
        createUser(ownerB);

        createMembership(tenantA, ownerA, "TENANT_OWNER");
        createMembership(tenantA, staffA, "TENANT_STAFF");
        createMembership(tenantB, ownerB, "TENANT_OWNER");

        createRole(managerRoleA, tenantA, "TENANT_MANAGER");
        createRole(staffRoleA, tenantA, "TENANT_STAFF");
        createRole(managerRoleB, tenantB, "TENANT_MANAGER");
    }

    @Test
    void ownerShouldAssignProtectedManagerRole() {
        accessManagement.assignTenantRole(
                authentication(ownerA, tenantA),
                tenantA,
                staffA,
                managerRoleA
        );

        assertEquals(
                1,
                countAssignment(tenantA, staffA, managerRoleA)
        );
    }

    @Test
    void ownerShouldAssignProtectedStaffRole() {
        accessManagement.assignTenantRole(
                authentication(ownerA, tenantA),
                tenantA,
                staffA,
                staffRoleA
        );

        assertEquals(
                1,
                countAssignment(tenantA, staffA, staffRoleA)
        );
    }

    @Test
    void repeatedAssignmentShouldNotDuplicateRecords() {
        JwtAuthenticationToken owner =
                authentication(ownerA, tenantA);

        accessManagement.assignTenantRole(
                owner, tenantA, staffA, managerRoleA
        );

        accessManagement.assignTenantRole(
                owner, tenantA, staffA, managerRoleA
        );

        assertEquals(
                1,
                countAssignment(tenantA, staffA, managerRoleA)
        );
    }

    @Test
    void ownerShouldRevokeProtectedManagerRole() {
        accessManagement.assignTenantRole(
                authentication(ownerA, tenantA),
                tenantA,
                staffA,
                managerRoleA
        );

        assertEquals(
                1,
                countAssignment(tenantA, staffA, managerRoleA)
        );

        accessManagement.revokeTenantRole(
                authentication(ownerA, tenantA),
                tenantA,
                staffA,
                managerRoleA
        );

        assertEquals(
                0,
                countAssignment(tenantA, staffA, managerRoleA)
        );
    }

    @Test
    void ownerShouldNotAssignTenantOwnerRole() {
        UUID ownerRoleId = UUID.randomUUID();

        createRole(
                ownerRoleId,
                tenantA,
                "TENANT_OWNER"
        );

        assertThrows(
                AccessDeniedException.class,
                () -> accessManagement.assignTenantRole(
                        authentication(ownerA, tenantA),
                        tenantA,
                        staffA,
                        ownerRoleId
                )
        );

        assertEquals(
                0,
                countAssignment(tenantA, staffA, ownerRoleId)
        );
    }

    @Test
    void ownerShouldNotAssignRoleFromAnotherTenant() {
        assertThrows(
                AccessDeniedException.class,
                () -> accessManagement.assignTenantRole(
                        authentication(ownerA, tenantA),
                        tenantA,
                        staffA,
                        managerRoleB
                )
        );

        assertEquals(
                0,
                countAssignment(tenantA, staffA, managerRoleB)
        );
    }

    @Test
    void staffShouldNotAssignRoles() {
        assertThrows(
                AccessDeniedException.class,
                () -> accessManagement.assignTenantRole(
                        authentication(staffA, tenantA),
                        tenantA,
                        staffA,
                        managerRoleA
                )
        );

        assertEquals(
                0,
                countAssignment(tenantA, staffA, managerRoleA)
        );
    }

    @Test
    void ownerFromAnotherTenantShouldNotManageAccess() {
        assertThrows(
                AccessDeniedException.class,
                () -> accessManagement.assignTenantRole(
                        authentication(ownerB, tenantB),
                        tenantA,
                        staffA,
                        managerRoleA
                )
        );

        assertEquals(
                0,
                countAssignment(tenantA, staffA, managerRoleA)
        );
    }

    @Test
    void assignmentShouldCreateAuditEvent() {
        accessManagement.assignTenantRole(
                authentication(ownerA, tenantA),
                tenantA,
                staffA,
                managerRoleA
        );

        Integer auditCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_audit_events
                        WHERE actor_user_id = ?
                          AND target_user_id = ?
                          AND tenant_id = ?
                          AND action = 'ROLE_ASSIGNED'
                        """,
                Integer.class,
                ownerA,
                staffA,
                tenantA
        );

        assertEquals(1, auditCount);
    }

    private void createTenant(UUID id) {
        jdbc.update(
                """
                        INSERT INTO tenants (
                            id, name, slug, status, timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', 'America/Sao_Paulo')
                        """,
                id,
                "Spa Teste " + id,
                "spa-" + id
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
                "user-" + id + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Usuário Teste"
        );
    }

    private void createMembership(
            UUID tenantId,
            UUID userId,
            String role
    ) {
        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id, user_id, role, status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                userId,
                role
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
                            id, tenant_id, code,
                            display_name, system_role, protected_role
                        )
                        VALUES (?, ?, ?, ?, TRUE, TRUE)
                        """,
                roleId,
                tenantId,
                code,
                code
        );
    }

    private int countAssignment(
            UUID tenantId,
            UUID userId,
            UUID roleId
    ) {
        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM tenant_access_assignments
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND role_id = ?
                        """,
                Integer.class,
                tenantId,
                userId,
                roleId
        );

        return count == null ? 0 : count;
    }

    private JwtAuthenticationToken authentication(
            UUID userId,
            UUID tenantId
    ) {

        Instant now = Instant.now();

        String role = userId.equals(ownerA)
                || userId.equals(ownerB)
                ? "TENANT_OWNER"
                : "TENANT_STAFF";

        Jwt jwt = new Jwt(
                "integration-test-token",
                now,
                now.plusSeconds(3600),
                Map.of("alg", "RS256"),
                Map.of(
                        "sub", userId.toString(),
                        "tenant_id", tenantId.toString(),
                        "context", "TENANT",
                        "role", role
                )
        );

        return new JwtAuthenticationToken(
                jwt,
                List.of()
        );
    }
}
