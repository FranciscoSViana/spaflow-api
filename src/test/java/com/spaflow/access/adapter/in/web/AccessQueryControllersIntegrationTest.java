package com.spaflow.access.adapter.in.web;

import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class AccessQueryControllersIntegrationTest {

    private static final String BASE =
            "/api/v1/access";

    private static final String NOT_FOUND_MESSAGE =
            "Recurso administrativo não encontrado.";

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_access_rest_test"
                    )
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void databaseProperties(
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
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID tenantA;

    private UUID tenantB;

    private UUID ownerA;

    private UUID ownerB;

    private UUID platformOwnerId;

    private UUID platformAdminId;

    private UUID staffA;

    private UUID staffB;

    private UUID roleA;

    private UUID roleB;

    private UUID platformRoleId;

    @BeforeEach
    void setUp() {

        tenantA = createTenant();

        tenantB = createTenant();

        ownerA = createUser();

        ownerB = createUser();

        staffA = createUser();

        staffB = createUser();

        platformOwnerId = createUser();

        platformAdminId = createUser();

        createMembership(
                tenantA,
                ownerA,
                "TENANT_OWNER"
        );

        createMembership(
                tenantB,
                ownerB,
                "TENANT_OWNER"
        );

        createMembership(
                tenantA,
                staffA,
                "TENANT_STAFF"
        );

        createMembership(
                tenantB,
                staffB,
                "TENANT_STAFF"
        );

        platformRoleId = findPlatformRole(
                "PLATFORM_OWNER"
        );

        createPlatformMembership(
                platformOwnerId,
                platformRoleId
        );

        createPlatformMembership(
                platformAdminId,
                findPlatformRole("PLATFORM_ADMIN")
        );

        roleA = createRole(
                tenantA,
                "QUERY_ROLE_A"
        );

        roleB = createRole(
                tenantB,
                "QUERY_ROLE_B"
        );

        grantPermission(
                roleA,
                "tenant.bookings.read"
        );

        grantPermission(
                roleB,
                "tenant.customers.read"
        );

        assignRole(
                tenantA,
                staffA,
                roleA
        );

        assignRole(
                tenantB,
                staffB,
                roleB
        );

        createOverride(
                tenantA,
                staffA,
                "tenant.bookings.read",
                "DENY"
        );
    }

    // =====================================================
    // CONSULTAS GLOBAIS
    // =====================================================

    @Test
    void shouldAllowPlatformOwnerToListPlatformUsers()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/users")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.content[?(@.id == '" + platformOwnerId + "')].recordNumber",
                        hasItem(jdbc.queryForObject(
                                "SELECT record_number::text FROM users WHERE id = ?",
                                String.class, platformOwnerId
                        ))
                ))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(platformOwnerId.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(platformAdminId.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        not(hasItem(staffA.toString()))
                ));
    }

    @Test
    void shouldAllowPlatformOwnerToListPlatformRoles()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[*].code",
                        hasItem("PLATFORM_OWNER")
                ))
                .andExpect(jsonPath(
                        "$[*].id",
                        not(hasItem(roleA.toString()))
                ))
                .andExpect(jsonPath(
                        "$[*].id",
                        not(hasItem(roleB.toString()))
                ));
    }

    @Test
    void shouldAllowPlatformOwnerToListPlatformPermissions()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/permissions")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[*].code",
                        hasItem("platform.roles.manage")
                ))
                .andExpect(jsonPath(
                        "$[*].scope",
                        not(hasItem("TENANT"))
                ));
    }

    @Test
    void shouldAllowPlatformOwnerToReadRolePermissions()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/roles/"
                                + platformRoleId
                                + "/permissions")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roleId")
                        .value(platformRoleId.toString()))
                .andExpect(jsonPath(
                        "$.permissions"
                ).isArray());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/users",
            "/roles",
            "/permissions"
    })
    void shouldRejectPlatformAdminFromOwnerQueries(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform" + endpoint)
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_ADMIN"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectForgedPlatformOwnerRoleClaim()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_OWNER"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedPlatformOwner()
            throws Exception {

        jdbc.update(
                """
                        UPDATE platform_access_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectBlockedPlatformOwner()
            throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET status = 'BLOCKED'
                        WHERE id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUnverifiedPlatformOwner()
            throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = NULL
                        WHERE id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // CONSULTAS DO ESTABELECIMENTO
    // =====================================================

    @Test
    void shouldAllowTenantOwnerToListOwnUsers()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/users")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.content[?(@.id == '" + ownerA + "')].recordNumber",
                        hasItem(jdbc.queryForObject(
                                "SELECT record_number::text FROM tenant_memberships WHERE tenant_id = ? AND user_id = ?",
                                String.class, tenantA, ownerA
                        ))
                ))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(ownerA.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(staffA.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        not(hasItem(ownerB.toString()))
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        not(hasItem(staffB.toString()))
                ));
    }

    @Test
    void shouldAllowTenantOwnerToListOwnRoles()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/roles")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[*].id",
                        hasItem(roleA.toString())
                ))
                .andExpect(jsonPath(
                        "$[*].id",
                        not(hasItem(roleB.toString()))
                ))
                .andExpect(jsonPath(
                        "$[*].id",
                        not(hasItem(platformRoleId.toString()))
                ));
    }

    @Test
    void shouldReturnOnlyTenantPermissionCatalog()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA)
                                + "/permissions")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[*].code",
                        hasItem("tenant.roles.manage")
                ))
                .andExpect(jsonPath(
                        "$[*].scope",
                        not(hasItem("PLATFORM"))
                ));
    }

    @Test
    void shouldReturnTenantRolePermissions()
            throws Exception {

        mockMvc.perform(
                        get(rolePermissionsUrl(
                                tenantA,
                                roleA
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath("$.roleId")
                        .value(roleA.toString()))
                .andExpect(jsonPath(
                        "$.permissions[*].code",
                        hasItem("tenant.bookings.read")
                ))
                .andExpect(jsonPath(
                        "$.permissions[*].code",
                        not(hasItem("tenant.customers.read"))
                ));
    }

    @Test
    void shouldReturnTenantUserRoles()
            throws Exception {

        mockMvc.perform(
                        get(userRolesUrl(
                                tenantA,
                                staffA
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath("$.userId")
                        .value(staffA.toString()))
                .andExpect(jsonPath(
                        "$.roles[*].id",
                        hasItem(roleA.toString())
                ))
                .andExpect(jsonPath(
                        "$.roles[*].id",
                        not(hasItem(roleB.toString()))
                ));
    }

    @Test
    void shouldReturnAssignedPermissionsAndOverridesSeparately()
            throws Exception {

        mockMvc.perform(
                        get(userPermissionsUrl(
                                tenantA,
                                staffA
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath("$.userId")
                        .value(staffA.toString()))
                .andExpect(jsonPath(
                        "$.assignedPermissions[*].code",
                        hasItem("tenant.bookings.read")
                ))
                .andExpect(jsonPath(
                        "$.overrides[0].permissionCode"
                ).value("tenant.bookings.read"))
                .andExpect(jsonPath(
                        "$.overrides[0].effect"
                ).value("DENY"));
    }

    // =====================================================
    // ISOLAMENTO MULTI-TENANT
    // =====================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "/users",
            "/roles",
            "/permissions"
    })
    void shouldRejectCrossTenantCollectionQueries(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantB) + endpoint)
                                .with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCrossTenantRolePermissionQuery()
            throws Exception {

        mockMvc.perform(
                        get(rolePermissionsUrl(
                                tenantB,
                                roleB
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCrossTenantUserRolesQuery()
            throws Exception {

        mockMvc.perform(
                        get(userRolesUrl(
                                tenantB,
                                staffB
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCrossTenantUserPermissionQuery()
            throws Exception {

        mockMvc.perform(
                        get(userPermissionsUrl(
                                tenantB,
                                staffB
                        )).with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectTenantOwnerFromPlatformQueries()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectStaffFromAdministrativeQueries()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/roles")
                                .with(
                                        TestAuthentication.tenant(
                                                staffA,
                                                tenantA,
                                                "TENANT_STAFF"
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectForgedTenantOwnerRoleClaim()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/roles")
                                .with(
                                        TestAuthentication.tenant(
                                                staffA,
                                                tenantA,
                                                "TENANT_OWNER"
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedTenantOwner()
            throws Exception {

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                tenantA,
                ownerA
        );

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/roles")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // EXCEÇÕES DE APLICAÇÃO E PROTEÇÃO CONTRA ENUMERAÇÃO
    // =====================================================

    @Test
    void shouldReturnNotFoundForUnknownTenantRole()
            throws Exception {

        assertNotFound(
                rolePermissionsUrl(
                        tenantA,
                        UUID.randomUUID()
                ),
                tenantOwnerA()
        );
    }

    @Test
    void shouldReturnNotFoundForRoleFromAnotherTenant()
            throws Exception {

        assertNotFound(
                rolePermissionsUrl(
                        tenantA,
                        roleB
                ),
                tenantOwnerA()
        );
    }

    @Test
    void shouldReturnNotFoundForPlatformRoleInTenantQuery()
            throws Exception {

        assertNotFound(
                rolePermissionsUrl(
                        tenantA,
                        platformRoleId
                ),
                tenantOwnerA()
        );
    }

    @Test
    void shouldReturnNotFoundForUnknownUser()
            throws Exception {

        assertNotFound(
                userRolesUrl(
                        tenantA,
                        UUID.randomUUID()
                ),
                tenantOwnerA()
        );
    }

    @Test
    void shouldReturnNotFoundForUserFromAnotherTenant()
            throws Exception {

        assertNotFound(
                userPermissionsUrl(
                        tenantA,
                        staffB
                ),
                tenantOwnerA()
        );
    }

    @Test
    void shouldReturnNotFoundForTenantRoleInPlatformQuery()
            throws Exception {

        assertNotFound(
                BASE + "/platform/roles/"
                        + roleA + "/permissions",
                platformOwner()
        );
    }

    @Test
    void shouldReturnNotFoundForUnknownPlatformRole()
            throws Exception {

        assertNotFound(
                BASE + "/platform/roles/"
                        + UUID.randomUUID()
                        + "/permissions",
                platformOwner()
        );
    }

    // =====================================================
    // ADMINISTRAÇÃO GLOBAL DE ESTABELECIMENTOS
    // =====================================================

    @Test
    void shouldAllowPlatformOwnerToQueryTenantA()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/users")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(staffA.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        not(hasItem(staffB.toString()))
                ));
    }

    @Test
    void shouldAllowPlatformOwnerToQueryTenantB()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantB) + "/users")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.content[*].id",
                        hasItem(staffB.toString())
                ))
                .andExpect(jsonPath(
                        "$.content[*].id",
                        not(hasItem(staffA.toString()))
                ));
    }

    @Test
    void shouldAllowPlatformOwnerToReadTenantRolePermissions()
            throws Exception {

        mockMvc.perform(
                        get(rolePermissionsUrl(
                                tenantA,
                                roleA
                        )).with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath(
                        "$.permissions[*].code",
                        hasItem("tenant.bookings.read")
                ));
    }

    @Test
    void shouldRejectPlatformAdminFromTenantOwnerQueries()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/roles")
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_ADMIN"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectPlatformOwnerForUnknownTenant()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(UUID.randomUUID())
                                + "/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // VALIDAÇÃO DE PAGINAÇÃO
    // =====================================================

    @Test
    void shouldRejectNegativePage()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/users")
                                .param("page", "-1")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectExcessivePageSize()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/users")
                                .param("size", "101")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnEmptyPageBeyondLastResult()
            throws Exception {

        mockMvc.perform(
                        get(tenantUrl(tenantA) + "/users")
                                .param("page", "100")
                                .param("size", "20")
                                .with(tenantOwnerA())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.page").value(100))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    // =====================================================
    // SUPORTE AOS TESTES
    // =====================================================

    private void assertNotFound(
            String endpoint,
            RequestPostProcessor authentication
    ) throws Exception {

        mockMvc.perform(
                        get(endpoint)
                                .with(authentication)
                )
                .andExpect(status().isNotFound())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail")
                        .value(NOT_FOUND_MESSAGE));
    }

    private RequestPostProcessor tenantOwnerA() {

        return TestAuthentication.tenant(
                ownerA,
                tenantA,
                "TENANT_OWNER"
        );
    }

    private RequestPostProcessor platformOwner() {

        return platformToken(
                platformOwnerId,
                "PLATFORM_OWNER"
        );
    }

    private RequestPostProcessor platformToken(
            UUID userId,
            String role
    ) {

        return jwt().jwt(token -> token
                .subject(userId.toString())
                .claim("context", "PLATFORM")
                .claim("role", role)
        );
    }

    private String tenantUrl(UUID tenantId) {

        return BASE + "/tenants/" + tenantId;
    }

    private String rolePermissionsUrl(
            UUID tenantId,
            UUID roleId
    ) {

        return tenantUrl(tenantId)
                + "/roles/"
                + roleId
                + "/permissions";
    }

    private String userRolesUrl(
            UUID tenantId,
            UUID userId
    ) {

        return tenantUrl(tenantId)
                + "/users/"
                + userId
                + "/roles";
    }

    private String userPermissionsUrl(
            UUID tenantId,
            UUID userId
    ) {

        return tenantUrl(tenantId)
                + "/users/"
                + userId
                + "/permissions";
    }

    // =====================================================
    // MASSA DE DADOS ISOLADA
    // =====================================================

    private UUID createTenant() {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (?, ?, ?, 'ACTIVE', ?)
                        """,
                id,
                "Spa Teste " + id,
                "spa-" + id,
                "America/Sao_Paulo"
        );

        return id;
    }

    private UUID createUser() {

        UUID id = UUID.randomUUID();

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
                "Usuario Teste " + id
        );

        return id;
    }

    private void createMembership(
            UUID tenantId,
            UUID userId,
            String role
    ) {

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            id,
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE')
                        """,
                UUID.randomUUID(),
                tenantId,
                userId,
                role
        );
    }

    private UUID findPlatformRole(String code) {

        return jdbc.queryForObject(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id IS NULL
                          AND code = ?
                        """,
                UUID.class,
                code
        );
    }

    private void createPlatformMembership(
            UUID userId,
            UUID roleId
    ) {

        jdbc.update(
                """
                        INSERT INTO platform_access_memberships (
                            user_id,
                            role_id,
                            status
                        )
                        VALUES (?, ?, 'ACTIVE')
                        """,
                userId,
                roleId
        );
    }

    private UUID createRole(
            UUID tenantId,
            String code
    ) {

        UUID id = UUID.randomUUID();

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
                id,
                tenantId,
                code,
                code
        );

        return id;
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
                            id,
                            tenant_id,
                            user_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                UUID.randomUUID(),
                tenantId,
                userId,
                permission,
                effect
        );
    }
}
