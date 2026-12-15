package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.out.TenantPermissionCatalogPort;
import com.spaflow.shared.security.PermissionAuthorizationService;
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
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class TenantEffectivePermissionsControllerIntegrationTest {

    private static final String ENDPOINT =
            "/api/v1/access/me/permissions";

    private static final String AVAILABILITY_CONTEXT =
            "/api/v1/availability/context";

    private static final String SERVICES_READ =
            "tenant.services.read";

    private static final String SERVICES_MANAGE =
            "tenant.services.manage";

    private static final String PROFESSIONALS_READ =
            "tenant.professionals.read";

    private static final String AVAILABILITY_READ =
            "tenant.availability.read";

    private static final String BOOKINGS_READ =
            "tenant.bookings.read";

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_effective_permissions_test")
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
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TenantPermissionCatalogPort catalog;

    @Autowired
    private PermissionAuthorizationService authorization;

    private UUID tenantA;

    private UUID tenantB;

    private UUID owner;

    private UUID staff;

    private UUID outsider;

    private UUID roleA;

    private UUID roleB;

    @BeforeEach
    void setUp() {

        tenantA = createTenant();

        tenantB = createTenant();

        owner = createUser();

        staff = createUser();

        outsider = createUser();

        createMembership(
                tenantA,
                owner,
                "TENANT_OWNER"
        );

        createMembership(
                tenantA,
                staff,
                "TENANT_STAFF"
        );

        roleA = createRole(tenantA);

        roleB = createRole(tenantB);

        grantPermission(roleA, SERVICES_READ);

        grantPermission(roleA, BOOKINGS_READ);

        grantPermission(roleB, PROFESSIONALS_READ);

        assignRole(tenantA, staff, roleA);
    }

    // =====================================================
    // AUTENTICACAO
    // =====================================================

    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mockMvc.perform(get(ENDPOINT))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectMalformedBearerToken()
            throws Exception {

        mockMvc.perform(
                        get(ENDPOINT)
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer invalid-token"
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectPlatformContext()
            throws Exception {

        request(
                jwt().jwt(token -> token
                        .subject(owner.toString())
                        .claim("context", "PLATFORM")
                        .claim("role", "PLATFORM_OWNER")
                        .claim("tenant_id", tenantA.toString())
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCustomerContext()
            throws Exception {

        request(
                jwt().jwt(token -> token
                        .subject(owner.toString())
                        .claim("context", "CUSTOMER")
                        .claim("role", "CUSTOMER")
                        .claim("tenant_id", tenantA.toString())
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectMissingTenantClaim()
            throws Exception {

        request(
                jwt().jwt(token -> token
                        .subject(staff.toString())
                        .claim("context", "TENANT")
                        .claim("role", "TENANT_STAFF")
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectInvalidTenantClaim()
            throws Exception {

        request(
                jwt().jwt(token -> token
                        .subject(staff.toString())
                        .claim("context", "TENANT")
                        .claim("role", "TENANT_STAFF")
                        .claim("tenant_id", "invalid-tenant")
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectInvalidSubject()
            throws Exception {

        request(
                jwt().jwt(token -> token
                        .subject("invalid-user")
                        .claim("context", "TENANT")
                        .claim("role", "TENANT_STAFF")
                        .claim("tenant_id", tenantA.toString())
                )
        ).andExpect(status().isForbidden());
    }

    // =====================================================
    // CONTRATO HTTP
    // =====================================================

    @Test
    void shouldReturnAuthenticatedUserAndTenant()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId")
                        .value(staff.toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath("$.permissions").isArray());
    }

    @Test
    void shouldDisableResponseCaching()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldReturnOnlyExpectedResponseProperties()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", aMapWithSize(3)))
                .andExpect(jsonPath("$.userId").exists())
                .andExpect(jsonPath("$.tenantId").exists())
                .andExpect(jsonPath("$.permissions").isArray());
    }

    @Test
    void shouldIgnoreExternalIdentityParameters()
            throws Exception {

        mockMvc.perform(
                        get(ENDPOINT)
                                .param(
                                        "tenantId",
                                        tenantB.toString()
                                )
                                .param(
                                        "userId",
                                        owner.toString()
                                )
                                .with(staffAuthentication())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId")
                        .value(staff.toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()));
    }

    // =====================================================
    // ELEGIBILIDADE
    // =====================================================

    @Test
    void shouldRejectUnknownUser()
            throws Exception {

        request(
                TestAuthentication.tenant(
                        UUID.randomUUID(),
                        tenantA,
                        "TENANT_STAFF"
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUnknownTenant()
            throws Exception {

        request(
                TestAuthentication.tenant(
                        staff,
                        UUID.randomUUID(),
                        "TENANT_STAFF"
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUserWithoutMembership()
            throws Exception {

        request(
                TestAuthentication.tenant(
                        outsider,
                        tenantA,
                        "TENANT_STAFF"
                )
        ).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DISABLED",
            "BLOCKED"
    })
    void shouldRejectInactiveUser(
            String userStatus
    ) throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET status = ?
                        WHERE id = ?
                        """,
                userStatus,
                staff
        );

        request(staffAuthentication())
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedTenant()
            throws Exception {

        jdbc.update(
                """
                        UPDATE tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantA
        );

        request(staffAuthentication())
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedMembership()
            throws Exception {

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                tenantA,
                staff
        );

        request(staffAuthentication())
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // RBAC
    // =====================================================

    @Test
    void shouldReturnPermissionsGrantedByRole()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(
                                BOOKINGS_READ,
                                SERVICES_READ
                        )
                ));
    }

    @Test
    void shouldNotGrantUnassignedPermission()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        not(hasItem(SERVICES_MANAGE))
                ));
    }

    @Test
    void shouldReturnEmptyListForMemberWithoutPermissions()
            throws Exception {

        removeRoleAssignment();

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasSize(0)
                ));
    }

    @Test
    void shouldReturnUniquePermissionsAcrossRoles()
            throws Exception {

        UUID additionalRole = createRole(tenantA);

        grantPermission(
                additionalRole,
                SERVICES_READ
        );

        assignRole(
                tenantA,
                staff,
                additionalRole
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(
                                BOOKINGS_READ,
                                SERVICES_READ
                        )
                ));
    }

    // =====================================================
    // OVERRIDES
    // =====================================================

    @Test
    void shouldIncludeExplicitAllowOverride()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_MANAGE,
                "ALLOW"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(SERVICES_MANAGE)
                ));
    }

    @Test
    void shouldApplyDenyBeforeRolePermission()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_READ,
                "DENY"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(BOOKINGS_READ)
                ));
    }

    @Test
    void shouldAllowIndividualPermissionWithoutRoleAssignment()
            throws Exception {

        removeRoleAssignment();

        createOverride(
                tenantA,
                staff,
                SERVICES_READ,
                "ALLOW"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(SERVICES_READ)
                ));
    }

    // =====================================================
    // TENANT OWNER
    // =====================================================

    @Test
    void shouldReturnCompleteTenantCatalogForOwner()
            throws Exception {

        List<String> expected =
                catalog.findTenantPermissionCodes();

        request(ownerAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(expected.toArray(String[]::new))
                ));
    }

    @Test
    void shouldExcludePlatformPermissionsForOwner()
            throws Exception {

        request(ownerAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        everyItem(startsWith("tenant."))
                ));
    }

    @Test
    void shouldNotTrustForgedOwnerRoleClaim()
            throws Exception {

        request(
                TestAuthentication.tenant(
                        staff,
                        tenantA,
                        "TENANT_OWNER"
                )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(
                                BOOKINGS_READ,
                                SERVICES_READ
                        )
                ));
    }

    // =====================================================
    // MULTI-TENANT
    // =====================================================

    @Test
    void shouldRejectTenantWithoutMembership()
            throws Exception {

        request(
                TestAuthentication.tenant(
                        staff,
                        tenantB,
                        "TENANT_STAFF"
                )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldResolveDifferentPermissionsForSameUser()
            throws Exception {

        createMembership(
                tenantB,
                staff,
                "TENANT_STAFF"
        );

        assignRole(
                tenantB,
                staff,
                roleB
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(
                                BOOKINGS_READ,
                                SERVICES_READ
                        )
                ));

        request(
                TestAuthentication.tenant(
                        staff,
                        tenantB,
                        "TENANT_STAFF"
                )
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantB.toString()))
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(PROFESSIONALS_READ)
                ));
    }

    @Test
    void shouldNotApplyOverrideFromAnotherTenant()
            throws Exception {

        createMembership(
                tenantB,
                staff,
                "TENANT_STAFF"
        );

        createOverride(
                tenantB,
                staff,
                SERVICES_READ,
                "DENY"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(SERVICES_READ)
                ));
    }

    // =====================================================
    // REVOGACAO ENTRE REQUISICOES
    // =====================================================

    @Test
    void shouldReflectRemovedRoleAssignment()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(SERVICES_READ)
                ));

        removeRoleAssignment();

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasSize(0)
                ));
    }

    @Test
    void shouldReflectRemovedRolePermission()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(SERVICES_READ)
                ));

        jdbc.update(
                """
                        DELETE FROM access_role_permissions
                        WHERE role_id = ?
                          AND permission_code = ?
                        """,
                roleA,
                SERVICES_READ
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(BOOKINGS_READ)
                ));
    }

    @Test
    void shouldReflectRemovedAllowOverride()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_MANAGE,
                "ALLOW"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(SERVICES_MANAGE)
                ));

        jdbc.update(
                """
                        DELETE FROM access_user_overrides
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND permission_code = ?
                        """,
                tenantA,
                staff,
                SERVICES_MANAGE
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        not(hasItem(SERVICES_MANAGE))
                ));
    }

    @Test
    void shouldReflectMembershipSuspension()
            throws Exception {

        request(staffAuthentication())
                .andExpect(status().isOk());

        jdbc.update(
                """
                        UPDATE tenant_memberships
                        SET status = 'SUSPENDED'
                        WHERE tenant_id = ?
                          AND user_id = ?
                        """,
                tenantA,
                staff
        );

        request(staffAuthentication())
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // EQUIVALENCIA COM AUTORIZADOR
    // =====================================================

    @Test
    void shouldMatchExistingAuthorizationService()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_READ,
                "DENY"
        );

        createOverride(
                tenantA,
                staff,
                SERVICES_MANAGE,
                "ALLOW"
        );

        JwtAuthenticationToken authentication =
                authorizationToken(
                        staff,
                        tenantA,
                        "TENANT_STAFF"
                );

        List<String> expected =
                catalog.findTenantPermissionCodes()
                        .stream()
                        .filter(permission ->
                                authorization.can(
                                        authentication,
                                        permission,
                                        tenantA
                                )
                        )
                        .sorted()
                        .toList();

        assertEquals(
                List.of(
                        BOOKINGS_READ,
                        SERVICES_MANAGE
                ),
                expected
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        contains(expected.toArray(String[]::new))
                ));
    }

    // =====================================================
    // ROTAS ADMINISTRATIVAS EXISTENTES
    // =====================================================

    @Test
    void shouldAllowCategoryListWithReadPermission()
            throws Exception {

        mockMvc.perform(
                        get("/api/v1/service-categories")
                                .with(staffAuthentication())
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectCategoryListAfterDenyOverride()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_READ,
                "DENY"
        );

        mockMvc.perform(
                        get("/api/v1/service-categories")
                                .with(staffAuthentication())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCategoryDetailWithoutPermission()
            throws Exception {

        createOverride(
                tenantA,
                staff,
                SERVICES_READ,
                "DENY"
        );

        mockMvc.perform(
                        get(
                                "/api/v1/service-categories/"
                                        + UUID.randomUUID()
                        ).with(staffAuthentication())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectAvailabilityContextWithoutPermission()
            throws Exception {

        mockMvc.perform(
                        get(AVAILABILITY_CONTEXT)
                                .with(staffAuthentication())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowAvailabilityContextWithPermission()
            throws Exception {

        grantPermission(
                roleA,
                AVAILABILITY_READ
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        hasItem(AVAILABILITY_READ)
                ));

        mockMvc.perform(
                        get(AVAILABILITY_CONTEXT)
                                .with(staffAuthentication())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tenantId")
                        .value(tenantA.toString()))
                .andExpect(jsonPath("$.timezone")
                        .value("America/Sao_Paulo"))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldRejectAvailabilityContextAfterRevocation()
            throws Exception {

        grantPermission(
                roleA,
                AVAILABILITY_READ
        );

        mockMvc.perform(
                        get(AVAILABILITY_CONTEXT)
                                .with(staffAuthentication())
                )
                .andExpect(status().isOk());

        createOverride(
                tenantA,
                staff,
                AVAILABILITY_READ,
                "DENY"
        );

        request(staffAuthentication())
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.permissions",
                        not(hasItem(AVAILABILITY_READ))
                ));

        mockMvc.perform(
                        get(AVAILABILITY_CONTEXT)
                                .with(staffAuthentication())
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // HELPERS HTTP E JWT
    // =====================================================

    private ResultActions request(
            RequestPostProcessor authentication
    ) throws Exception {

        return mockMvc.perform(
                get(ENDPOINT).with(authentication)
        );
    }

    private RequestPostProcessor staffAuthentication() {

        return TestAuthentication.tenant(
                staff,
                tenantA,
                "TENANT_STAFF"
        );
    }

    private RequestPostProcessor ownerAuthentication() {

        return TestAuthentication.tenant(
                owner,
                tenantA,
                "TENANT_OWNER"
        );
    }

    private JwtAuthenticationToken authorizationToken(
            UUID userId,
            UUID tenantId,
            String role
    ) {

        Instant now = Instant.now();

        Jwt token = Jwt.withTokenValue("integration-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .claim("context", "TENANT")
                .claim("tenant_id", tenantId.toString())
                .claim("role", role)
                .build();

        return new JwtAuthenticationToken(
                token,
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_" + role
                        )
                )
        );
    }

    // =====================================================
    // MASSA DE DADOS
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

    private UUID createRole(
            UUID tenantId
    ) {

        UUID id = UUID.randomUUID();

        String code = "ROLE_" + id.toString()
                .replace("-", "")
                .toUpperCase(java.util.Locale.ROOT);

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

    private void removeRoleAssignment() {

        int affected = jdbc.update(
                """
                        DELETE FROM tenant_access_assignments
                        WHERE tenant_id = ?
                          AND user_id = ?
                          AND role_id = ?
                        """,
                tenantA,
                staff,
                roleA
        );

        assertEquals(1, affected);
    }
}
