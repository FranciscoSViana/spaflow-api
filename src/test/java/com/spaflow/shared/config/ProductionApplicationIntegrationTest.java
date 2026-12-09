package com.spaflow.shared.config;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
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
class ProductionApplicationIntegrationTest {

    private static final String HEALTH =
            "/actuator/health";

    private static final String CSRF =
            "/api/v1/auth/csrf";

    private static final String LOGIN =
            "/api/v1/auth/login";

    private static final String ALLOWED_ORIGIN =
            ProductionIntegrationProperties.ALLOWED_ORIGIN;

    private static final String JWT_ISSUER =
            ProductionIntegrationProperties.JWT_ISSUER;

    private static final String JWT_AUDIENCE =
            ProductionIntegrationProperties.JWT_AUDIENCE;

    private static final String JWT_KEY_ID =
            ProductionIntegrationProperties.JWT_KEY_ID;

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName(
                            "spaflow_production_integration"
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
    private ApplicationContext applicationContext;

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private Environment environment;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private Flyway flyway;

    @Autowired
    private JwtEncoder jwtEncoder;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private FilterChainProxy springSecurityFilterChain;

    private MockMvc mvc;

    @BeforeEach
    void configureMockMvc() {

        mvc = MockMvcBuilders
                .webAppContextSetup(
                        webApplicationContext
                )
                .addFilters(
                        springSecurityFilterChain
                )
                .build();
    }

    // ==========================================
    // 1. CONTEXTO DE PRODUÇÃO
    // ==========================================

    @Test
    void shouldInitializeCompleteApplicationContext() {

        assertNotNull(applicationContext);
        assertNotNull(webApplicationContext);
        assertNotNull(dataSource);
        assertNotNull(flyway);
        assertNotNull(jwtEncoder);
        assertNotNull(jwtDecoder);
    }

    @Test
    void shouldActivateProductionProfile() {

        assertTrue(
                Arrays.asList(
                        environment.getActiveProfiles()
                ).contains("prod")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "local-bootstrap",
            "test",
            "dev"
    })
    void shouldNotActivateIncompatibleProfiles(
            String profile
    ) {

        assertFalse(
                Arrays.asList(
                        environment.getActiveProfiles()
                ).contains(profile)
        );
    }

    @Test
    void shouldActivateProductionSecurityValidation() {

        assertTrue(
                applicationContext.containsBean(
                        "productionSecurityValidation"
                )
        );
    }

    @Test
    void shouldLoadProductionJwtIssuer() {

        assertEquals(
                JWT_ISSUER,
                environment.getRequiredProperty(
                        "spaflow.security.jwt.issuer"
                )
        );
    }

    @Test
    void shouldLoadProductionJwtKeyId() {

        assertEquals(
                JWT_KEY_ID,
                environment.getRequiredProperty(
                        "spaflow.security.jwt.key-id"
                )
        );
    }

    @Test
    void shouldConfigureExactlyThreeSecurityChains() {

        assertEquals(
                3,
                springSecurityFilterChain
                        .getFilterChains()
                        .size()
        );
    }

    // ==========================================
    // 2. POSTGRESQL E FLYWAY
    // ==========================================

    @Test
    void shouldConnectOnlyToDisposableDatabase()
            throws Exception {

        try (
                Connection connection =
                        dataSource.getConnection()
        ) {

            assertEquals(
                    POSTGRES.getJdbcUrl(),
                    connection.getMetaData().getURL()
            );

            assertEquals(
                    POSTGRES.getDatabaseName(),
                    connection.getCatalog()
            );
        }
    }

    @Test
    void shouldUsePostgreSql17() {

        Integer version = jdbc.queryForObject(
                """
                        SELECT current_setting(
                            'server_version_num'
                        )::integer
                        """,
                Integer.class
        );

        assertNotNull(version);

        assertEquals(
                17,
                version / 10_000
        );
    }

    @Test
    void shouldValidateFlywayMigrations() {

        assertDoesNotThrow(
                flyway::validate
        );
    }

    @Test
    void shouldNotHavePendingMigrations() {

        assertEquals(
                0,
                flyway.info().pending().length
        );
    }

    @Test
    void shouldNotHaveFailedMigrations() {

        Integer failedMigrations =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)::integer
                                FROM flyway_schema_history
                                WHERE success = false
                                """,
                        Integer.class
                );

        assertEquals(
                0,
                failedMigrations
        );
    }

    @Test
    void shouldHaveAppliedVersion57OrLater() {

        var current =
                flyway.info().current();

        assertNotNull(current);
        assertNotNull(current.getVersion());

        assertTrue(
                current.getVersion().compareTo(
                        org.flywaydb.core.api.MigrationVersion
                                .fromVersion("57")
                ) >= 0
        );
    }

    // ==========================================
    // 3. CONFIGURAÇÕES DE PRODUÇÃO
    // ==========================================

    @Test
    void shouldValidateHibernateSchema() {

        assertProperty(
                "spring.jpa.hibernate.ddl-auto",
                "validate"
        );
    }

    @Test
    void shouldDisableOpenSessionInView() {

        assertProperty(
                "spring.jpa.open-in-view",
                "false"
        );
    }

    @Test
    void shouldDisableSqlLogging() {

        assertProperty(
                "spring.jpa.show-sql",
                "false"
        );
    }

    @Test
    void shouldDisableFlywayClean() {

        assertProperty(
                "spring.flyway.clean-disabled",
                "true"
        );
    }

    @Test
    void shouldDisableFlywayOutOfOrder() {

        assertProperty(
                "spring.flyway.out-of-order",
                "false"
        );
    }

    @Test
    void shouldDisableFlywayBaselineOnMigrate() {

        assertProperty(
                "spring.flyway.baseline-on-migrate",
                "false"
        );
    }

    @Test
    void shouldDisableSwaggerConfiguration() {

        assertProperty(
                "springdoc.swagger-ui.enabled",
                "false"
        );
    }

    @Test
    void shouldDisableOpenApiConfiguration() {

        assertProperty(
                "springdoc.api-docs.enabled",
                "false"
        );
    }

    @Test
    void shouldExposeOnlyHealthActuatorConfiguration() {

        assertProperty(
                "management.endpoints.web.exposure.include",
                "health"
        );
    }

    @Test
    void shouldDisableForwardedHeaderProcessing() {

        assertProperty(
                "server.forward-headers-strategy",
                "none"
        );
    }

    @Test
    void shouldEnableBookingExpiration() {

        assertProperty(
                "spaflow.booking.expiration.enabled",
                "true"
        );
    }

    @Test
    void shouldEnableSecurityAuditScheduler() {

        assertProperty(
                "spaflow.security.audit.outbox.scheduler-enabled",
                "true"
        );
    }

    @Test
    void shouldEnableRateLimitCleanup() {

        assertProperty(
                "spaflow.security.rate-limit.cleanup.enabled",
                "true"
        );
    }

    // ==========================================
    // 4. ACTUATOR
    // ==========================================

    @Test
    void shouldExposePublicHealthCheck()
            throws Exception {

        mvc.perform(
                        get(HEALTH)
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("UP")
                );
    }

    @Test
    void shouldNotExposeHealthDetails()
            throws Exception {

        mvc.perform(
                        get(HEALTH)
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.details")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.components")
                                .doesNotExist()
                );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/actuator/env",
            "/actuator/configprops",
            "/actuator/beans",
            "/actuator/loggers",
            "/actuator/heapdump",
            "/actuator/threaddump",
            "/actuator/metrics",
            "/actuator/mappings",
            "/actuator/info",
            "/actuator/scheduledtasks"
    })
    void shouldNotExposeAdministrativeActuatorEndpoints(
            String path
    ) throws Exception {

        int status = mvc.perform(
                        get(path)
                                .secure(true)
                )
                .andReturn()
                .getResponse()
                .getStatus();

        assertBlocked(status);
    }

    // ==========================================
    // 5. SWAGGER E OPENAPI
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            "/swagger-ui.html",
            "/swagger-ui/index.html",
            "/swagger-ui/swagger-initializer.js",
            "/v3/api-docs",
            "/v3/api-docs.yaml",
            "/v3/api-docs/swagger-config"
    })
    void shouldNotExposeApiDocumentation(
            String path
    ) throws Exception {

        int status = mvc.perform(
                        get(path)
                                .secure(true)
                )
                .andReturn()
                .getResponse()
                .getStatus();

        assertBlocked(status);
    }

    // ==========================================
    // 6. CORS
    // ==========================================

    @Test
    void shouldAllowConfiguredProductionOrigin()
            throws Exception {

        mvc.perform(
                        options(LOGIN)
                                .secure(true)
                                .header(
                                        "Origin",
                                        ALLOWED_ORIGIN
                                )
                                .header(
                                        "Access-Control-Request-Method",
                                        "POST"
                                )
                                .header(
                                        "Access-Control-Request-Headers",
                                        "Content-Type,X-XSRF-TOKEN"
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                "Access-Control-Allow-Origin",
                                ALLOWED_ORIGIN
                        )
                )
                .andExpect(
                        header().string(
                                "Access-Control-Allow-Credentials",
                                "true"
                        )
                );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://evil.example",
            "http://localhost:4200",
            "http://app.spaflow.example",
            "https://app.spaflow.example.evil.example",
            "null"
    })
    void shouldRejectUntrustedProductionOrigins(
            String origin
    ) throws Exception {

        mvc.perform(
                        options(LOGIN)
                                .secure(true)
                                .header(
                                        "Origin",
                                        origin
                                )
                                .header(
                                        "Access-Control-Request-Method",
                                        "POST"
                                )
                )
                .andExpect(status().isForbidden())
                .andExpect(
                        header().doesNotExist(
                                "Access-Control-Allow-Origin"
                        )
                );
    }

    @Test
    void shouldRejectUnsupportedCorsMethod()
            throws Exception {

        mvc.perform(
                        options(LOGIN)
                                .secure(true)
                                .header(
                                        "Origin",
                                        ALLOWED_ORIGIN
                                )
                                .header(
                                        "Access-Control-Request-Method",
                                        "TRACE"
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUnsupportedCorsHeader()
            throws Exception {

        mvc.perform(
                        options(LOGIN)
                                .secure(true)
                                .header(
                                        "Origin",
                                        ALLOWED_ORIGIN
                                )
                                .header(
                                        "Access-Control-Request-Method",
                                        "POST"
                                )
                                .header(
                                        "Access-Control-Request-Headers",
                                        "X-Untrusted-Header"
                                )
                )
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // 7. CSRF E COOKIES
    // ==========================================

    @Test
    void shouldExposeCsrfEndpoint()
            throws Exception {

        mvc.perform(
                        get(CSRF)
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(
                        cookie().exists(
                                "XSRF-TOKEN"
                        )
                );
    }

    @Test
    void shouldIssueSecureProductionCsrfCookie()
            throws Exception {

        var response = mvc.perform(
                        get(CSRF)
                                .secure(false)
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        var cookie =
                response.getCookie("XSRF-TOKEN");

        assertNotNull(cookie);
        assertTrue(cookie.getSecure());
        assertFalse(cookie.isHttpOnly());
        assertEquals("/", cookie.getPath());
        assertNull(cookie.getDomain());

        assertEquals(
                "Strict",
                cookie.getAttribute("SameSite")
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout"
    })
    void shouldRejectAuthenticationMutationWithoutCsrf(
            String path
    ) throws Exception {

        mvc.perform(
                        post(path)
                                .secure(true)
                                .contentType(
                                        "application/json"
                                )
                                .content("{}")
                )
                .andExpect(status().isForbidden());
    }

    // ==========================================
    // 8. HEADERS HTTP
    // ==========================================

    @ParameterizedTest
    @ValueSource(strings = {
            HEALTH,
            CSRF
    })
    void shouldApplySecurityHeadersToPublicEndpoints(
            String path
    ) throws Exception {

        mvc.perform(
                        get(path)
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                "X-Frame-Options",
                                "DENY"
                        )
                )
                .andExpect(
                        header().string(
                                "X-Content-Type-Options",
                                "nosniff"
                        )
                )
                .andExpect(
                        header().string(
                                "Referrer-Policy",
                                "no-referrer"
                        )
                )
                .andExpect(
                        header().string(
                                "Content-Security-Policy",
                                SecurityHeadersPolicy
                                        .API_CONTENT_SECURITY_POLICY
                        )
                )
                .andExpect(
                        header().string(
                                "Permissions-Policy",
                                SecurityHeadersPolicy
                                        .PERMISSIONS_POLICY
                        )
                )
                .andExpect(
                        header().string(
                                "Strict-Transport-Security",
                                containsString(
                                        "max-age=31536000"
                                )
                        )
                );
    }

    @Test
    void shouldPreventCachingOfCsrfResponse()
            throws Exception {

        mvc.perform(
                        get(CSRF)
                                .secure(true)
                )
                .andExpect(
                        header().string(
                                "Cache-Control",
                                containsString("no-store")
                        )
                );
    }

    @Test
    void shouldNotTrustSpoofedForwardedProto()
            throws Exception {

        mvc.perform(
                        get(HEALTH)
                                .secure(false)
                                .header(
                                        "X-Forwarded-Proto",
                                        "https"
                                )
                )
                .andExpect(
                        header().doesNotExist(
                                "Strict-Transport-Security"
                        )
                );
    }

    // ==========================================
    // 9. JWT REALMENTE ASSINADO
    // ==========================================

    @Test
    void shouldEncodeAndDecodeValidSignedJwt() {

        UUID userId =
                UUID.randomUUID();

        UUID tenantId =
                UUID.randomUUID();

        String token = signedToken(
                JWT_ISSUER,
                JWT_AUDIENCE,
                userId,
                tenantId,
                Instant.now(),
                300
        );

        Jwt decoded =
                jwtDecoder.decode(token);

        assertEquals(
                userId.toString(),
                decoded.getSubject()
        );

        assertEquals(
                tenantId.toString(),
                decoded.getClaimAsString(
                        "tenant_id"
                )
        );

        assertEquals(
                "TENANT_OWNER",
                decoded.getClaimAsString("role")
        );
    }

    @Test
    void shouldRejectSignedJwtWithInvalidIssuer() {

        String token = signedToken(
                "https://invalid.example",
                JWT_AUDIENCE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now(),
                300
        );

        assertThrows(
                org.springframework.security.oauth2.jwt
                        .JwtException.class,
                () -> jwtDecoder.decode(token)
        );
    }

    @Test
    void shouldRejectSignedJwtWithInvalidAudience() {

        String token = signedToken(
                JWT_ISSUER,
                "invalid-audience",
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now(),
                300
        );

        assertThrows(
                org.springframework.security.oauth2.jwt
                        .JwtException.class,
                () -> jwtDecoder.decode(token)
        );
    }

    @Test
    void shouldRejectExpiredSignedJwt() {

        String token = signedToken(
                JWT_ISSUER,
                JWT_AUDIENCE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now().minusSeconds(600),
                300
        );

        assertThrows(
                org.springframework.security.oauth2.jwt
                        .JwtException.class,
                () -> jwtDecoder.decode(token)
        );
    }

    @Test
    void shouldRejectSignedJwtWithExcessiveLifetime() {

        String token = signedToken(
                JWT_ISSUER,
                JWT_AUDIENCE,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Instant.now(),
                901
        );

        assertThrows(
                org.springframework.security.oauth2.jwt
                        .JwtException.class,
                () -> jwtDecoder.decode(token)
        );
    }

    @Test
    void shouldRejectMalformedBearerToken()
            throws Exception {

        mvc.perform(
                        get("/api/v1/bookings")
                                .secure(true)
                                .header(
                                        "Authorization",
                                        "Bearer invalid-token"
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectUnauthenticatedAdministrativeRequest()
            throws Exception {

        mvc.perform(
                        get("/api/v1/bookings")
                                .secure(true)
                )
                .andExpect(status().isUnauthorized());
    }

    // ==========================================
    // HELPERS
    // ==========================================

    private void assertProperty(
            String name,
            String expected
    ) {

        assertEquals(
                expected,
                environment.getRequiredProperty(name),
                () -> "Propriedade inesperada: " + name
        );
    }

    private void assertBlocked(int status) {

        assertTrue(
                status == 401
                        || status == 403
                        || status == 404,
                () -> "Endpoint não bloqueado. HTTP "
                        + status
        );
    }

    private String signedToken(
            String issuer,
            String audience,
            UUID userId,
            UUID tenantId,
            Instant issuedAt,
            long lifetimeSeconds
    ) {

        JwsHeader header =
                JwsHeader.with(
                                SignatureAlgorithm.RS256
                        )
                        .keyId(JWT_KEY_ID)
                        .build();

        JwtClaimsSet claims =
                JwtClaimsSet.builder()
                        .issuer(issuer)
                        .audience(List.of(audience))
                        .subject(userId.toString())
                        .issuedAt(issuedAt)
                        .expiresAt(
                                issuedAt.plusSeconds(
                                        lifetimeSeconds
                                )
                        )
                        .id(
                                UUID.randomUUID()
                                        .toString()
                        )
                        .claim(
                                "role",
                                "TENANT_OWNER"
                        )
                        .claim(
                                "tenant_id",
                                tenantId.toString()
                        )
                        .build();

        return jwtEncoder.encode(
                        JwtEncoderParameters.from(
                                header,
                                claims
                        )
                )
                .getTokenValue();
    }
}
