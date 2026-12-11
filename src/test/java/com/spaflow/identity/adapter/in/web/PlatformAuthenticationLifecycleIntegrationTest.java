package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.shared.config.ProductionIntegrationProperties;
import jakarta.servlet.http.Cookie;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.MOCK
)
@ActiveProfiles(
        profiles = "prod",
        inheritProfiles = false
)
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PlatformAuthenticationLifecycleIntegrationTest {

    private static final String PLATFORM_AUTH =
            "/api/v1/platform/auth";

    private static final String TENANT_AUTH =
            "/api/v1/auth";

    private static final String PLATFORM_COOKIE =
            "spaflow_platform_refresh";

    private static final String TENANT_COOKIE =
            "spaflow_refresh";

    private static final String CSRF_COOKIE =
            "XSRF-TOKEN";

    private static final String PASSWORD =
            "Integration-Test-Password-2026!";

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_authentication_lifecycle"
                    )
                    .withUsername("spaflow_test")
                    .withPassword(
                            UUID.randomUUID().toString()
                    );

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {

        ProductionIntegrationProperties.register(
                registry,
                POSTGRES
        );
    }

    @Autowired
    private WebApplicationContext applicationContext;

    @Autowired
    private FilterChainProxy securityFilterChain;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PasswordHasherPort passwordHasher;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private Flyway flyway;

    private final ObjectMapper objectMapper =
            new ObjectMapper();

    private MockMvc mvc;

    private UUID platformUserId;

    private UUID tenantUserId;

    private UUID tenantId;

    private String platformEmail;

    private String tenantEmail;

    private String clientIp;

    @BeforeEach
    void setUp() {

        mvc = MockMvcBuilders
                .webAppContextSetup(applicationContext)
                .addFilters(securityFilterChain)
                .build();

        platformUserId = UUID.randomUUID();
        tenantUserId = UUID.randomUUID();
        tenantId = UUID.randomUUID();

        platformEmail =
                "platform-" + platformUserId + "@spaflow.test";

        tenantEmail =
                "tenant-" + tenantUserId + "@spaflow.test";

        // IP exclusivo por teste para evitar interferência
        // entre os contadores persistidos de rate limiting.
        clientIp = "2001:db8::"
                + platformUserId.toString()
                .replace("-", "")
                .substring(0, 4)
                + ":"
                + platformUserId.toString()
                .replace("-", "")
                .substring(4, 8);

        createTenant();

        String passwordHash =
                passwordHasher.hash(PASSWORD);

        createUser(
                platformUserId,
                platformEmail,
                passwordHash
        );

        createUser(
                tenantUserId,
                tenantEmail,
                passwordHash
        );

        createPlatformMembership();

        createTenantMembership();
    }

    // =====================================================
    // 1. FLYWAY E V060
    // =====================================================

    @Test
    void shouldApplyAndValidateMigrationV060() {

        assertDoesNotThrow(flyway::validate);

        assertEquals(
                0,
                flyway.info().pending().length
        );

        Integer applied = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM flyway_schema_history
                        WHERE version = '060'
                          AND success = true
                        """,
                Integer.class
        );

        assertEquals(1, applied);
    }

    @Test
    void shouldHaveValidatedContextConstraints() {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM pg_constraint
                        WHERE conrelid =
                            'refresh_session_families'::regclass
                          AND conname IN (
                            'ck_refresh_family_authentication_context',
                            'ck_refresh_family_context_tenant'
                          )
                          AND convalidated = true
                        """,
                Integer.class
        );

        assertEquals(2, count);
    }

    @ParameterizedTest
    @CsvSource({
            "PLATFORM,true",
            "CUSTOMER,true",
            "TENANT,false",
            "INVALID,false",
            "INVALID,true"
    })
    void shouldRejectInvalidFamilyContext(
            String context,
            boolean includeTenant
    ) {

        UUID familyTenant = includeTenant
                ? tenantId
                : null;

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                INSERT INTO refresh_session_families (
                                    id,
                                    user_id,
                                    tenant_id,
                                    authentication_context
                                )
                                VALUES (?, ?, ?, ?)
                                """,
                        UUID.randomUUID(),
                        platformUserId,
                        familyTenant,
                        context
                )
        );
    }

    // =====================================================
    // 2. LOGIN GLOBAL
    // =====================================================

    @Test
    void shouldAuthenticatePlatformOwner()
            throws Exception {

        MvcResult result = platformLogin();

        Jwt jwt = decodeAccessToken(result);

        assertEquals(
                platformUserId.toString(),
                jwt.getSubject()
        );

        assertEquals(
                "PLATFORM",
                jwt.getClaimAsString("context")
        );

        assertEquals(
                "PLATFORM_OWNER",
                jwt.getClaimAsString("role")
        );

        assertFalse(
                jwt.getClaims().containsKey("tenant_id")
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertRefreshCookie(
                result,
                PLATFORM_COOKIE,
                PLATFORM_AUTH
        );
    }

    @Test
    void shouldRejectInvalidPlatformPassword()
            throws Exception {

        platformLogin(
                platformEmail,
                "incorrect-password"
        ).andExpect(
                status().isUnauthorized()
        );

        assertEquals(
                0,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );
    }

    @Test
    void shouldRejectPlatformLoginWithoutCsrf()
            throws Exception {

        mvc.perform(
                request(PLATFORM_AUTH + "/login")
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                platformCredentials(
                                        platformEmail,
                                        PASSWORD
                                )
                        )
        ).andExpect(
                status().isForbidden()
        );

        assertEquals(
                0,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );
    }

    @Test
    void shouldRejectTenantUserWithoutPlatformMembership()
            throws Exception {

        platformLogin(
                tenantEmail,
                PASSWORD
        ).andExpect(
                status().isUnauthorized()
        );

        assertEquals(
                0,
                activeFamilies(
                        tenantUserId,
                        "PLATFORM"
                )
        );
    }

    @Test
    void shouldRejectSuspendedPlatformMembership()
            throws Exception {

        jdbc.update(
                """
                        UPDATE platform_access_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                        """,
                platformUserId
        );

        platformLogin(
                platformEmail,
                PASSWORD
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectUnverifiedPlatformUser()
            throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = NULL
                        WHERE id = ?
                        """,
                platformUserId
        );

        platformLogin(
                platformEmail,
                PASSWORD
        ).andExpect(
                status().isUnauthorized()
        );
    }

    // =====================================================
    // 3. REFRESH GLOBAL
    // =====================================================

    @Test
    void shouldRotatePlatformRefreshToken()
            throws Exception {

        MvcResult login = platformLogin();

        Cookie original = refreshCookie(
                login,
                PLATFORM_COOKIE
        );

        MvcResult refreshed = mutateSession(
                PLATFORM_AUTH + "/refresh",
                original
        ).andExpect(
                status().isOk()
        ).andReturn();

        Cookie replacement = refreshCookie(
                refreshed,
                PLATFORM_COOKIE
        );

        assertNotEquals(
                original.getValue(),
                replacement.getValue()
        );

        Jwt jwt = decodeAccessToken(refreshed);

        assertEquals(
                platformUserId.toString(),
                jwt.getSubject()
        );

        assertEquals(
                "PLATFORM",
                jwt.getClaimAsString("context")
        );

        assertFalse(
                jwt.getClaims().containsKey("tenant_id")
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                1,
                activeSessions(
                        platformUserId,
                        "PLATFORM"
                )
        );
    }

    @Test
    void shouldRevokeFamilyWhenRefreshTokenIsReused()
            throws Exception {

        Cookie original = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        MvcResult rotated = mutateSession(
                PLATFORM_AUTH + "/refresh",
                original
        ).andExpect(
                status().isOk()
        ).andReturn();

        Cookie replacement = refreshCookie(
                rotated,
                PLATFORM_COOKIE
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                original
        ).andExpect(
                status().isUnauthorized()
        );

        assertEquals(
                0,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                0,
                activeSessions(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                "REUSE_DETECTED",
                revocationReason(platformUserId)
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                replacement
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectRefreshAfterPlatformMembershipSuspension()
            throws Exception {

        Cookie cookie = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        jdbc.update(
                """
                        UPDATE platform_access_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                        """,
                platformUserId
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                cookie
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectRefreshWithoutCsrf()
            throws Exception {

        Cookie cookie = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        mvc.perform(
                request(PLATFORM_AUTH + "/refresh")
                        .cookie(cookie)
        ).andExpect(
                status().isForbidden()
        );

        // A rejeição por CSRF não deve consumir
        // nem revogar o refresh token legítimo.
        mutateSession(
                PLATFORM_AUTH + "/refresh",
                cookie
        ).andExpect(
                status().isOk()
        );
    }

    // =====================================================
    // 4. LOGOUT GLOBAL
    // =====================================================

    @Test
    void shouldLogoutAndRevokePlatformSession()
            throws Exception {

        Cookie original = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        MvcResult logout = mutateSession(
                PLATFORM_AUTH + "/logout",
                original
        ).andExpect(
                status().isNoContent()
        ).andReturn();

        Cookie expired = refreshCookie(
                logout,
                PLATFORM_COOKIE
        );

        assertEquals(
                0,
                expired.getMaxAge()
        );

        assertEquals(
                0,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                0,
                activeSessions(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                "LOGOUT",
                revocationReason(platformUserId)
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                original
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectLogoutWithoutCsrf()
            throws Exception {

        Cookie cookie = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        mvc.perform(
                request(PLATFORM_AUTH + "/logout")
                        .cookie(cookie)
        ).andExpect(
                status().isForbidden()
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );
    }

    // =====================================================
    // 5. ISOLAMENTO ENTRE CONTEXTOS
    // =====================================================

    @Test
    void shouldRejectTenantRefreshInPlatformContext()
            throws Exception {

        Cookie tenantCookie = refreshCookie(
                tenantLogin(),
                TENANT_COOKIE
        );

        Cookie forged = new Cookie(
                PLATFORM_COOKIE,
                tenantCookie.getValue()
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                forged
        ).andExpect(
                status().isUnauthorized()
        );

        assertEquals(
                1,
                activeFamilies(
                        tenantUserId,
                        "TENANT"
                )
        );

        mutateSession(
                TENANT_AUTH + "/refresh",
                tenantCookie
        ).andExpect(
                status().isOk()
        );
    }

    @Test
    void shouldRejectPlatformRefreshInTenantContext()
            throws Exception {

        Cookie platformCookie = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        Cookie forged = new Cookie(
                TENANT_COOKIE,
                platformCookie.getValue()
        );

        mutateSession(
                TENANT_AUTH + "/refresh",
                forged
        ).andExpect(
                status().isUnauthorized()
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                platformCookie
        ).andExpect(
                status().isOk()
        );
    }

    @Test
    void shouldNotRevokePlatformSessionThroughTenantLogout()
            throws Exception {

        Cookie platformCookie = refreshCookie(
                platformLogin(),
                PLATFORM_COOKIE
        );

        Cookie forged = new Cookie(
                TENANT_COOKIE,
                platformCookie.getValue()
        );

        MvcResult result = mutateSession(
                TENANT_AUTH + "/logout",
                forged
        ).andReturn();

        assertTrue(
                result.getResponse().getStatus() == 204
                        || result.getResponse().getStatus() == 401
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        mutateSession(
                PLATFORM_AUTH + "/refresh",
                platformCookie
        ).andExpect(
                status().isOk()
        );
    }

    @Test
    void shouldNotRevokeTenantSessionThroughPlatformLogout()
            throws Exception {

        Cookie tenantCookie = refreshCookie(
                tenantLogin(),
                TENANT_COOKIE
        );

        Cookie forged = new Cookie(
                PLATFORM_COOKIE,
                tenantCookie.getValue()
        );

        MvcResult result = mutateSession(
                PLATFORM_AUTH + "/logout",
                forged
        ).andReturn();

        assertTrue(
                result.getResponse().getStatus() == 204
                        || result.getResponse().getStatus() == 401
        );

        assertEquals(
                1,
                activeFamilies(
                        tenantUserId,
                        "TENANT"
                )
        );

        mutateSession(
                TENANT_AUTH + "/refresh",
                tenantCookie
        ).andExpect(
                status().isOk()
        );
    }

    @Test
    void shouldPersistIndependentTenantAndPlatformSessions()
            throws Exception {

        MvcResult platform = platformLogin();

        MvcResult tenant = tenantLogin();

        Jwt platformJwt = decodeAccessToken(platform);

        Jwt tenantJwt = decodeAccessToken(tenant);

        assertEquals(
                "PLATFORM",
                platformJwt.getClaimAsString("context")
        );

        assertEquals(
                "TENANT",
                tenantJwt.getClaimAsString("context")
        );

        assertEquals(
                tenantId.toString(),
                tenantJwt.getClaimAsString("tenant_id")
        );

        assertFalse(
                platformJwt.getClaims()
                        .containsKey("tenant_id")
        );

        assertRefreshCookie(
                platform,
                PLATFORM_COOKIE,
                PLATFORM_AUTH
        );

        assertRefreshCookie(
                tenant,
                TENANT_COOKIE,
                TENANT_AUTH
        );

        assertEquals(
                1,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );

        assertEquals(
                1,
                activeFamilies(
                        tenantUserId,
                        "TENANT"
                )
        );
    }

    // =====================================================
    // 6. RATE LIMITING HTTP
    // =====================================================

    @Test
    void shouldRejectExcessivePlatformLoginRequests()
            throws Exception {

        for (int attempt = 0; attempt < 10; attempt++) {

            platformLogin(
                    platformEmail,
                    "incorrect-password"
            ).andExpect(
                    status().isUnauthorized()
            );
        }

        platformLogin(
                platformEmail,
                "incorrect-password"
        ).andExpect(
                status().isTooManyRequests()
        ).andExpect(
                header().exists("Retry-After")
        );

        assertEquals(
                0,
                activeFamilies(
                        platformUserId,
                        "PLATFORM"
                )
        );
    }

    // =====================================================
    // 7. FIXTURES POSTGRESQL
    // =====================================================

    private void createTenant() {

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
                "Spa Authentication Integration",
                "auth-integration-" + tenantId
        );
    }

    private void createUser(
            UUID userId,
            String email,
            String passwordHash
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
                email,
                passwordHash,
                "Authentication Integration User"
        );
    }

    private void createPlatformMembership() {

        int affected = jdbc.update(
                """
                        INSERT INTO platform_access_memberships (
                            user_id,
                            role_id,
                            status
                        )
                        SELECT ?, id, 'ACTIVE'
                        FROM access_roles
                        WHERE tenant_id IS NULL
                          AND code = 'PLATFORM_OWNER'
                        """,
                platformUserId
        );

        assertEquals(1, affected);
    }

    private void createTenantMembership() {

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (
                            ?, ?, 'TENANT_OWNER', 'ACTIVE'
                        )
                        """,
                tenantId,
                tenantUserId
        );
    }

    // =====================================================
    // 8. AUXILIARES HTTP
    // =====================================================

    private MockHttpServletRequestBuilder request(
            String path
    ) {

        return post(path)
                .secure(true)
                .with(request -> {

                    request.setRemoteAddr(clientIp);

                    return request;
                })
                .header(
                        HttpHeaders.USER_AGENT,
                        "SpaFlow-Integration-Test"
                );
    }

    private CsrfCredentials csrf()
            throws Exception {

        MvcResult result = mvc.perform(
                get(TENANT_AUTH + "/csrf")
                        .secure(true)
        ).andExpect(
                status().isOk()
        ).andReturn();

        Cookie cookie = result.getResponse()
                .getCookie(CSRF_COOKIE);

        assertNotNull(
                cookie,
                "Cookie CSRF não encontrado"
        );

        var body = objectMapper.readTree(
                result.getResponse()
                        .getContentAsString()
        );

        String headerName = body
                .get("headerName")
                .asString();

        String token = body
                .get("token")
                .asString();

        assertFalse(headerName.isBlank());
        assertFalse(token.isBlank());

        return new CsrfCredentials(
                cookie,
                headerName,
                token
        );
    }

    private ResultActions platformLogin(
            String email,
            String password
    ) throws Exception {

        CsrfCredentials csrf = csrf();

        return mvc.perform(
                request(PLATFORM_AUTH + "/login")
                        .cookie(csrf.cookie())
                        .header(
                                csrf.headerName(),
                                csrf.token()
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                platformCredentials(
                                        email,
                                        password
                                )
                        )
        );
    }

    private MvcResult platformLogin()
            throws Exception {

        return platformLogin(
                platformEmail,
                PASSWORD
        ).andExpect(
                status().isOk()
        ).andExpect(
                jsonPath("$.accessToken").isNotEmpty()
        ).andExpect(
                jsonPath("$.context").value("PLATFORM")
        ).andExpect(
                jsonPath("$.role").value("PLATFORM_OWNER")
        ).andReturn();
    }

    private MvcResult tenantLogin()
            throws Exception {

        CsrfCredentials csrf = csrf();

        String body = objectMapper
                .createObjectNode()
                .put("email", tenantEmail)
                .put("password", PASSWORD)
                .put("tenantId", tenantId.toString())
                .toString();

        return mvc.perform(
                request(TENANT_AUTH + "/login")
                        .cookie(csrf.cookie())
                        .header(
                                csrf.headerName(),
                                csrf.token()
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(body)
        ).andExpect(
                status().isOk()
        ).andExpect(
                jsonPath("$.accessToken").isNotEmpty()
        ).andReturn();
    }

    private String platformCredentials(
            String email,
            String password
    ) {

        return objectMapper
                .createObjectNode()
                .put("email", email)
                .put("password", password)
                .toString();
    }

    private ResultActions mutateSession(
            String path,
            Cookie refreshCookie
    ) throws Exception {

        CsrfCredentials csrf = csrf();

        return mvc.perform(
                request(path)
                        .cookie(
                                csrf.cookie(),
                                refreshCookie
                        )
                        .header(
                                csrf.headerName(),
                                csrf.token()
                        )
        );
    }

    private Jwt decodeAccessToken(
            MvcResult result
    ) throws Exception {

        String accessToken = objectMapper
                .readTree(
                        result.getResponse()
                                .getContentAsString()
                )
                .get("accessToken")
                .asString();

        return jwtDecoder.decode(accessToken);
    }

    private Cookie refreshCookie(
            MvcResult result,
            String name
    ) {

        Cookie cookie = result.getResponse()
                .getCookie(name);

        assertNotNull(
                cookie,
                "Cookie esperado não encontrado: " + name
        );

        return cookie;
    }

    private void assertRefreshCookie(
            MvcResult result,
            String name,
            String path
    ) {

        Cookie cookie = refreshCookie(
                result,
                name
        );

        assertTrue(cookie.isHttpOnly());
        assertTrue(cookie.getSecure());
        assertEquals(path, cookie.getPath());
        assertTrue(cookie.getMaxAge() > 0);

        assertEquals(
                "Strict",
                cookie.getAttribute("SameSite")
        );

        assertNull(cookie.getDomain());

        assertTrue(
                result.getResponse()
                        .getHeaders(HttpHeaders.CACHE_CONTROL)
                        .stream()
                        .anyMatch(value ->
                                value.contains("no-store")
                        )
        );
    }

    // =====================================================
    // 9. VERIFICAÇÕES DE PERSISTÊNCIA
    // =====================================================

    private int activeFamilies(
            UUID userId,
            String context
    ) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM refresh_session_families
                        WHERE user_id = ?
                          AND authentication_context = ?
                          AND revoked_at IS NULL
                        """,
                Integer.class,
                userId,
                context
        );

        return count == null ? 0 : count;
    }

    private int activeSessions(
            UUID userId,
            String context
    ) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM refresh_sessions s
                        JOIN refresh_session_families f
                          ON f.id = s.family_id
                        WHERE f.user_id = ?
                          AND f.authentication_context = ?
                          AND s.revoked_at IS NULL
                        """,
                Integer.class,
                userId,
                context
        );

        return count == null ? 0 : count;
    }

    private String revocationReason(
            UUID userId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT revocation_reason
                        FROM refresh_session_families
                        WHERE user_id = ?
                          AND authentication_context = 'PLATFORM'
                        """,
                String.class,
                userId
        );
    }

    private record CsrfCredentials(
            Cookie cookie,
            String headerName,
            String token
    ) {
    }
}
