package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.domain.model.AccessAssignmentModels.PermissionEffect;
import com.spaflow.access.domain.model.AccessAssignmentModels.PermissionOverride;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcAccessAssignmentQueryAdapterIntegrationTest {

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String BOOKING_MANAGE =
            "tenant.bookings.manage";

    private static final String CUSTOMER_READ =
            "tenant.customers.read";

    private static final String PLATFORM_READ =
            "platform.tenants.read";

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_assignment_test")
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
    private JdbcAccessAssignmentQueryAdapter adapter;

    private UUID tenantA;
    private UUID tenantB;

    private UUID sharedUser;
    private UUID userA;
    private UUID userB;
    private UUID emptyUser;

    private UUID roleA;
    private UUID secondRoleA;
    private UUID emptyRoleA;
    private UUID roleB;
    private UUID platformRole;

    @BeforeEach
    void setUp() {

        tenantA = UUID.randomUUID();
        tenantB = UUID.randomUUID();

        sharedUser = UUID.randomUUID();
        userA = UUID.randomUUID();
        userB = UUID.randomUUID();
        emptyUser = UUID.randomUUID();

        roleA = UUID.randomUUID();
        secondRoleA = UUID.randomUUID();
        emptyRoleA = UUID.randomUUID();
        roleB = UUID.randomUUID();
        platformRole = UUID.randomUUID();

        createTenant(tenantA);
        createTenant(tenantB);

        createUser(sharedUser);
        createUser(userA);
        createUser(userB);
        createUser(emptyUser);

        createMembership(tenantA, sharedUser);
        createMembership(tenantB, sharedUser);

        createMembership(tenantA, userA);
        createMembership(tenantB, userB);
        createMembership(tenantA, emptyUser);

        createRole(roleA, tenantA, "QUERY_ROLE_A");
        createRole(secondRoleA, tenantA, "QUERY_SECOND_A");
        createRole(emptyRoleA, tenantA, "QUERY_EMPTY_A");
        createRole(roleB, tenantB, "QUERY_ROLE_B");

        createRole(
                platformRole,
                null,
                "QUERY_" + platformRole.toString()
                        .replace("-", "")
                        .toUpperCase(java.util.Locale.ROOT)
        );

        grantPermission(roleA, BOOKING_READ);
        grantPermission(roleA, BOOKING_MANAGE);

        grantPermission(secondRoleA, BOOKING_READ);

        grantPermission(roleB, CUSTOMER_READ);

        grantPermission(platformRole, PLATFORM_READ);

        assignRole(tenantA, sharedUser, roleA);
        assignRole(tenantA, sharedUser, secondRoleA);
        assignRole(tenantB, sharedUser, roleB);

        assignRole(tenantA, userA, roleA);
        assignRole(tenantB, userB, roleB);

        createOverride(
                tenantA,
                sharedUser,
                BOOKING_MANAGE,
                "DENY"
        );

        createOverride(
                tenantA,
                sharedUser,
                CUSTOMER_READ,
                "ALLOW"
        );

        createOverride(
                tenantB,
                sharedUser,
                BOOKING_READ,
                "ALLOW"
        );
    }

    @Test
    void shouldIdentifyExistingPlatformRole() {

        assertTrue(
                adapter.platformRoleExists(platformRole)
        );
    }

    @Test
    void shouldNotIdentifyTenantRoleAsPlatformRole() {

        assertFalse(
                adapter.platformRoleExists(roleA)
        );
    }

    @Test
    void shouldRejectUnknownPlatformRole() {

        assertFalse(
                adapter.platformRoleExists(
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldIdentifyRoleInsideTenant() {

        assertTrue(
                adapter.tenantRoleExists(
                        tenantA,
                        roleA
                )
        );
    }

    @Test
    void shouldRejectRoleFromAnotherTenant() {

        assertFalse(
                adapter.tenantRoleExists(
                        tenantA,
                        roleB
                )
        );
    }

    @Test
    void shouldRejectPlatformRoleInsideTenant() {

        assertFalse(
                adapter.tenantRoleExists(
                        tenantA,
                        platformRole
                )
        );
    }

    @Test
    void shouldIdentifyExistingTenantMembership() {

        assertTrue(
                adapter.tenantMembershipExists(
                        tenantA,
                        userA
                )
        );
    }

    @Test
    void shouldRejectMembershipFromAnotherTenant() {

        assertFalse(
                adapter.tenantMembershipExists(
                        tenantA,
                        userB
                )
        );
    }

    @Test
    void shouldIdentifySharedUserMembershipsIndependently() {

        assertTrue(
                adapter.tenantMembershipExists(
                        tenantA,
                        sharedUser
                )
        );

        assertTrue(
                adapter.tenantMembershipExists(
                        tenantB,
                        sharedUser
                )
        );
    }

    @Test
    void shouldReturnPlatformRolePermissions() {

        var permissions =
                adapter.findPlatformRolePermissions(
                        platformRole
                );

        assertEquals(
                List.of(PLATFORM_READ),
                permissionCodes(permissions)
        );

        assertEquals(
                PermissionScope.PLATFORM,
                permissions.getFirst().scope()
        );
    }

    @Test
    void shouldNotExposeTenantRoleThroughPlatformQuery() {

        assertTrue(
                adapter.findPlatformRolePermissions(
                        roleA
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnTenantRolePermissionsInOrder() {

        var permissions =
                adapter.findTenantRolePermissions(
                        tenantA,
                        roleA
                );

        assertEquals(
                List.of(
                        BOOKING_MANAGE,
                        BOOKING_READ
                ),
                permissionCodes(permissions)
        );

        assertTrue(
                permissions.stream().allMatch(
                        permission ->
                                permission.scope()
                                        == PermissionScope.TENANT
                )
        );
    }

    @Test
    void shouldNotExposePermissionsFromAnotherTenantRole() {

        assertTrue(
                adapter.findTenantRolePermissions(
                        tenantA,
                        roleB
                ).isEmpty()
        );
    }

    @Test
    void shouldNotExposePlatformRoleThroughTenantQuery() {

        assertTrue(
                adapter.findTenantRolePermissions(
                        tenantA,
                        platformRole
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyPermissionsForExistingEmptyRole() {

        assertTrue(
                adapter.tenantRoleExists(
                        tenantA,
                        emptyRoleA
                )
        );

        assertTrue(
                adapter.findTenantRolePermissions(
                        tenantA,
                        emptyRoleA
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnOnlyRolesFromRequestedTenant() {

        var roles = adapter.findTenantUserRoles(
                tenantA,
                sharedUser
        );

        assertEquals(2, roles.size());

        assertTrue(
                roles.stream().allMatch(
                        role -> tenantA.equals(
                                role.tenantId()
                        )
                )
        );

        assertEquals(
                List.of(roleA, secondRoleA),
                roles.stream()
                        .map(RoleSummary::id)
                        .toList()
        );
    }

    @Test
    void shouldReturnDifferentRolesForSharedUserInTenantB() {

        var roles = adapter.findTenantUserRoles(
                tenantB,
                sharedUser
        );

        assertEquals(1, roles.size());

        assertEquals(
                roleB,
                roles.getFirst().id()
        );

        assertEquals(
                tenantB,
                roles.getFirst().tenantId()
        );
    }

    @Test
    void shouldNotExposeRolesOfUserWithoutMembership() {

        assertTrue(
                adapter.findTenantUserRoles(
                        tenantA,
                        userB
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyRolesForUnassignedUser() {

        assertTrue(
                adapter.tenantMembershipExists(
                        tenantA,
                        emptyUser
                )
        );

        assertTrue(
                adapter.findTenantUserRoles(
                        tenantA,
                        emptyUser
                ).isEmpty()
        );
    }

    @Test
    void shouldDeduplicatePermissionsFromMultipleRoles() {

        var permissions =
                adapter.findAssignedTenantPermissions(
                        tenantA,
                        sharedUser
                );

        assertEquals(
                List.of(
                        BOOKING_MANAGE,
                        BOOKING_READ
                ),
                permissionCodes(permissions)
        );
    }

    @Test
    void shouldIsolateAssignedPermissionsOfSharedUser() {

        var permissions =
                adapter.findAssignedTenantPermissions(
                        tenantB,
                        sharedUser
                );

        assertEquals(
                List.of(CUSTOMER_READ),
                permissionCodes(permissions)
        );
    }

    @Test
    void shouldNotExposePermissionsWithoutMembership() {

        assertTrue(
                adapter.findAssignedTenantPermissions(
                        tenantA,
                        userB
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnAllowAndDenyOverridesSeparately() {

        var overrides =
                adapter.findTenantUserOverrides(
                        tenantA,
                        sharedUser
                );

        assertEquals(2, overrides.size());

        assertEquals(
                BOOKING_MANAGE,
                overrides.get(0).permissionCode()
        );

        assertEquals(
                PermissionEffect.DENY,
                overrides.get(0).effect()
        );

        assertEquals(
                CUSTOMER_READ,
                overrides.get(1).permissionCode()
        );

        assertEquals(
                PermissionEffect.ALLOW,
                overrides.get(1).effect()
        );
    }

    @Test
    void shouldIsolateOverridesOfSharedUser() {

        var overrides =
                adapter.findTenantUserOverrides(
                        tenantB,
                        sharedUser
                );

        assertEquals(1, overrides.size());

        PermissionOverride override =
                overrides.getFirst();

        assertEquals(
                BOOKING_READ,
                override.permissionCode()
        );

        assertEquals(
                PermissionEffect.ALLOW,
                override.effect()
        );
    }

    @Test
    void shouldNotExposeOverridesWithoutMembership() {

        assertTrue(
                adapter.findTenantUserOverrides(
                        tenantA,
                        userB
                ).isEmpty()
        );
    }

    @Test
    void shouldReturnEmptyOverridesForUserWithoutOverrides() {

        assertTrue(
                adapter.findTenantUserOverrides(
                        tenantA,
                        emptyUser
                ).isEmpty()
        );
    }

    @Test
    void shouldPreserveAssignedPermissionDespiteDenyOverride() {

        var assigned =
                adapter.findAssignedTenantPermissions(
                        tenantA,
                        sharedUser
                );

        var overrides =
                adapter.findTenantUserOverrides(
                        tenantA,
                        sharedUser
                );

        assertTrue(
                permissionCodes(assigned)
                        .contains(BOOKING_MANAGE)
        );

        assertTrue(
                overrides.stream().anyMatch(
                        override ->
                                BOOKING_MANAGE.equals(
                                        override.permissionCode()
                                )
                                        && override.effect()
                                        == PermissionEffect.DENY
                )
        );
    }

    private List<String> permissionCodes(
            List<PermissionSummary> permissions
    ) {

        return permissions.stream()
                .map(PermissionSummary::code)
                .toList();
    }

    private void createTenant(UUID id) {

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
                        VALUES (?, ?, ?, ?, false, false)
                        """,
                roleId,
                tenantId,
                code,
                code
        );
    }

    private void grantPermission(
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

    private void assignRole(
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

    private void createOverride(
            UUID tenantId,
            UUID userId,
            String permission,
            String effect
    ) {

        jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            tenant_id,
                            user_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                tenantId,
                userId,
                permission,
                effect
        );
    }
}
