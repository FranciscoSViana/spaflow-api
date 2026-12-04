package com.spaflow.identity.integration;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import com.spaflow.shared.config.JwtProperties;
import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class AuthHttpIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_test")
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
    private UserRepositoryPort userRepository;

    @Autowired
    private TenantMembershipRepositoryPort membershipRepository;

    @Autowired
    private TenantRepositoryPort tenantRepository;

    @Autowired
    private PasswordHasherPort passwordHasher;

    @Autowired
    private JwtDecoder jwtDecoder;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JwtProperties jwtProperties;

    @Autowired
    private JdbcTemplate jdbc;

    private static final String PROTECTED_ENDPOINT = "/api/v1/services";

    private static final String ALLOWED_ORIGIN = "http://localhost:4200";

    private static final String FORBIDDEN_ORIGIN = "https://untrusted.example.test";

    private enum InvalidJwtScenario {

        EXPIRED,
        NOT_YET_VALID,

        WRONG_ISSUER,
        MISSING_ISSUER,

        WRONG_AUDIENCE,
        MISSING_AUDIENCE,

        MISSING_SUBJECT,
        INVALID_SUBJECT,

        MISSING_EXPIRATION,

        MISSING_TENANT,
        INVALID_TENANT,

        MISSING_ROLE,
        UNKNOWN_ROLE
    }

    @Test
    void shouldReturnCsrfToken() throws Exception {

        MvcResult result = mockMvc.perform(
                        get("/api/v1/auth/csrf")
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.headerName")
                                .value("X-XSRF-TOKEN")
                )
                .andExpect(
                        jsonPath("$.token").isNotEmpty()
                )
                .andReturn();

        var response = result.getResponse();

        assertNotNull(
                response.getCookie("XSRF-TOKEN"),
                "O cookie XSRF-TOKEN não foi emitido"
        );

        assertFalse(
                response.getCookie("XSRF-TOKEN").isHttpOnly()
        );

        assertEquals(
                "/",
                response.getCookie("XSRF-TOKEN").getPath()
        );
    }

    @Test
    void shouldRejectLoginWithoutCsrfToken() throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "email": "teste@spaflow.com.br",
                                          "password": "senha-invalida",
                                          "tenantId": "00000000-0000-0000-0000-000000000001"
                                        }
                                        """)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectRefreshWithoutCsrfToken() throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLogoutWithoutCsrfToken() throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/logout")
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectInvalidCredentialsWithValidCsrf() throws Exception {

        mockMvc.perform(
                        withRealCsrf(
                                post("/api/v1/auth/login")
                        )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "email": "inexistente@spaflow.com.br",
                                          "password": "SenhaInvalida123!",
                                          "tenantId": "00000000-0000-0000-0000-000000000001"
                                        }
                                        """)
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldLoginSuccessfullyAndIssueRefreshCookie() throws Exception {

        LoginFixture fixture = createLoginFixture();

        String requestBody = """
                {
                  "email": "%s",
                  "password": "%s",
                  "tenantId": "%s"
                }
                """.formatted(
                fixture.email(),
                fixture.password(),
                fixture.tenantId()
        );

        MvcResult result = mockMvc.perform(
                        withRealCsrf(
                                post("/api/v1/auth/login")
                        )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestBody)
                )
                .andExpect(status().isOk())
                .andExpect(cookie().exists("spaflow_refresh"))
                .andExpect(cookie().httpOnly("spaflow_refresh", true))
                .andExpect(cookie().secure("spaflow_refresh", true))
                .andExpect(cookie().path("spaflow_refresh", "/api/v1/auth"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();

        String responseBody = result.getResponse().getContentAsString();

        JsonNode response = objectMapper.readTree(responseBody);

        String accessToken = response.get("accessToken").stringValue();

        Jwt jwt = jwtDecoder.decode(accessToken);

        assertEquals(
                fixture.userId().toString(),
                jwt.getSubject()
        );

        assertEquals(
                fixture.tenantId().toString(),
                jwt.getClaimAsString("tenant_id")
        );

        assertEquals(
                "TENANT_OWNER",
                jwt.getClaimAsString("role")
        );

        assertEquals(
                "RS256",
                jwt.getHeaders().get("alg")
        );

        assertNotNull(jwt.getIssuedAt());
        assertNotNull(jwt.getExpiresAt());
        assertNotNull(jwt.getId());

        assertTrue(
                jwt.getExpiresAt().isAfter(Instant.now())
        );
    }

    @Test
    void shouldPreventCachingCsrfResponse() throws Exception {

        mockMvc.perform(
                        get("/api/v1/auth/csrf")
                )
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                "Cache-Control",
                                "no-store"
                        )
                )
                .andExpect(
                        jsonPath("$.headerName")
                                .value("X-XSRF-TOKEN")
                )
                .andExpect(
                        jsonPath("$.token").isNotEmpty()
                )
                .andExpect(
                        cookie().exists("XSRF-TOKEN")
                );
    }

    @Test
    void shouldAllowProtectedResourceWithRealJwt()
            throws Exception {

        LoginFixture fixture =
                createAuthorizedJwtFixture();

        String token = validAccessToken(fixture);

        mockMvc.perform(
                        get(PROTECTED_ENDPOINT)
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldRejectProtectedResourceWithoutJwt()
            throws Exception {

        mockMvc.perform(
                        get(PROTECTED_ENDPOINT)
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectJwtWithTamperedSignature()
            throws Exception {

        LoginFixture fixture =
                createLoginFixture();

        String token = validAccessToken(fixture);

        String[] parts = token.split("\\.");

        assertEquals(3, parts.length);

        byte[] signature = Base64.getUrlDecoder()
                .decode(parts[2]);

        signature[0] = (byte) (signature[0] ^ 1);

        String tamperedSignature =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(signature);

        String tamperedToken =
                parts[0] + "." +
                        parts[1] + "." +
                        tamperedSignature;

        assertNotEquals(token, tamperedToken);

        assertJwtRejected(tamperedToken);
    }

    @Test
    void shouldRejectJwtSignedWithAnotherRsaKey()
            throws Exception {

        LoginFixture fixture =
                createLoginFixture();

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(2048);

        var anotherKeyPair =
                generator.generateKeyPair();

        String token = signToken(
                validClaims(fixture).build(),
                JWSAlgorithm.RS256,
                anotherKeyPair.getPrivate()
        );

        assertJwtRejected(token);
    }

    @Test
    void shouldRejectJwtSignedWithRs512()
            throws Exception {

        LoginFixture fixture =
                createLoginFixture();

        String token = signToken(
                validClaims(fixture).build(),
                JWSAlgorithm.RS512,
                testPrivateKey()
        );

        assertJwtRejected(token);
    }

    @ParameterizedTest(name = "JWT invalido: {0}")
    @EnumSource(InvalidJwtScenario.class)
    void shouldRejectJwtWithInvalidClaims(
            InvalidJwtScenario scenario
    ) throws Exception {

        LoginFixture fixture =
                createLoginFixture();

        String token = invalidAccessToken(
                fixture,
                scenario
        );

        assertJwtRejected(token);
    }

    @Test
    void shouldRejectOpaqueTokenInAdministrativeEndpoint()
            throws Exception {

        String opaqueToken = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(
                        UUID.randomUUID()
                                .toString()
                                .getBytes(
                                        java.nio.charset
                                                .StandardCharsets.UTF_8
                                )
                );

        assertJwtRejected(opaqueToken);
    }

    @Test
    void shouldDenyUnknownRouteEvenWithValidJwt()
            throws Exception {

        LoginFixture fixture =
                createAuthorizedJwtFixture();

        String token = validAccessToken(fixture);

        mockMvc.perform(
                        get("/api/v1/security-unknown-route")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowCorsPreflightFromConfiguredOrigin()
            throws Exception {

        mockMvc.perform(
                        options(PROTECTED_ENDPOINT)
                                .header(
                                        HttpHeaders.ORIGIN,
                                        ALLOWED_ORIGIN
                                )
                                .header(
                                        HttpHeaders
                                                .ACCESS_CONTROL_REQUEST_METHOD,
                                        "GET"
                                )
                                .header(
                                        HttpHeaders
                                                .ACCESS_CONTROL_REQUEST_HEADERS,
                                        "Authorization"
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                HttpHeaders
                                        .ACCESS_CONTROL_ALLOW_ORIGIN,
                                ALLOWED_ORIGIN
                        )
                )
                .andExpect(
                        header().string(
                                HttpHeaders
                                        .ACCESS_CONTROL_ALLOW_CREDENTIALS,
                                "true"
                        )
                );
    }

    @Test
    void shouldRejectCorsPreflightFromUntrustedOrigin()
            throws Exception {

        mockMvc.perform(
                        options(PROTECTED_ENDPOINT)
                                .header(
                                        HttpHeaders.ORIGIN,
                                        FORBIDDEN_ORIGIN
                                )
                                .header(
                                        HttpHeaders
                                                .ACCESS_CONTROL_REQUEST_METHOD,
                                        "GET"
                                )
                                .header(
                                        HttpHeaders
                                                .ACCESS_CONTROL_REQUEST_HEADERS,
                                        "Authorization"
                                )
                )
                .andExpect(status().isForbidden())
                .andExpect(
                        header().doesNotExist(
                                HttpHeaders
                                        .ACCESS_CONTROL_ALLOW_ORIGIN
                        )
                );
    }

    private MockHttpServletRequestBuilder withRealCsrf(MockHttpServletRequestBuilder request) throws Exception {

        MvcResult csrfResult = mockMvc.perform(
                        get("/api/v1/auth/csrf")
                )
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();

        JsonNode csrfBody = objectMapper.readTree(
                csrfResult.getResponse().getContentAsString()
        );

        String headerName = csrfBody.get("headerName").stringValue();
        String token = csrfBody.get("token").stringValue();

        var csrfCookie = csrfResult.getResponse().getCookie("XSRF-TOKEN");

        assertNotNull(csrfCookie);

        return request
                .cookie(csrfCookie)
                .header(headerName, token);
    }

    private LoginFixture createLoginFixture() {

        Tenant tenant = Tenant.create(
                "Spa da Lu",
                "spa-da-lu-" + UUID.randomUUID(),
                "America/Sao_Paulo"
        );

        tenantRepository.save(tenant);

        String password = "SenhaForte123!";

        Instant now = Instant.now();

        User user = new User(
                UUID.randomUUID(),
                "login-" + UUID.randomUUID() + "@spaflow.test",
                passwordHasher.hash(password),
                "Usuário de Integração",
                UserStatus.ACTIVE,
                now,
                now,
                now
        );

        userRepository.save(user);

        TenantMembership membership = TenantMembership.create(
                tenant.getId(),
                user.id(),
                TenantRole.TENANT_OWNER
        );

        membershipRepository.save(membership);

        return new LoginFixture(
                tenant.getId(),
                user.id(),
                user.email(),
                password
        );
    }

    private PrivateKey testPrivateKey() throws Exception {

        byte[] encoded = Base64.getDecoder()
                .decode(TestJwtKeys.privateKeyBase64());

        return KeyFactory.getInstance("RSA")
                .generatePrivate(
                        new PKCS8EncodedKeySpec(encoded)
                );
    }

    private JWTClaimsSet.Builder validClaims(
            LoginFixture fixture
    ) {

        Instant now = Instant.now();

        return new JWTClaimsSet.Builder()
                .issuer(jwtProperties.issuer())
                .audience(
                        List.of(jwtProperties.audience())
                )
                .subject(fixture.userId().toString())
                .issueTime(Date.from(now))
                .notBeforeTime(
                        Date.from(now.minusSeconds(5))
                )
                .expirationTime(
                        Date.from(now.plusSeconds(600))
                )
                .jwtID(UUID.randomUUID().toString())
                .claim(
                        "tenant_id",
                        fixture.tenantId().toString()
                )
                .claim("role", "TENANT_OWNER");
    }

    private String signToken(
            JWTClaimsSet claims,
            JWSAlgorithm algorithm,
            PrivateKey privateKey
    ) throws Exception {

        JWSHeader header = new JWSHeader.Builder(
                algorithm
        )
                .keyID(jwtProperties.keyId())
                .build();

        SignedJWT jwt = new SignedJWT(
                header,
                claims
        );

        jwt.sign(
                new RSASSASigner(privateKey)
        );

        return jwt.serialize();
    }

    private String validAccessToken(
            LoginFixture fixture
    ) throws Exception {

        return signToken(
                validClaims(fixture).build(),
                JWSAlgorithm.RS256,
                testPrivateKey()
        );
    }

    private LoginFixture createAuthorizedJwtFixture() {

        LoginFixture fixture = createLoginFixture();

        jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, 'ALLOW')
                        ON CONFLICT (
                            user_id,
                            tenant_id,
                            permission_code
                        )
                        WHERE tenant_id IS NOT NULL
                        DO UPDATE SET effect = 'ALLOW'
                        """,
                fixture.userId(),
                fixture.tenantId(),
                "tenant.services.read"
        );

        return fixture;
    }

    private String invalidAccessToken(
            LoginFixture fixture,
            InvalidJwtScenario scenario
    ) throws Exception {

        JWTClaimsSet.Builder claims =
                validClaims(fixture);

        Instant now = Instant.now();

        switch (scenario) {

            case EXPIRED -> {
                claims.issueTime(
                        Date.from(now.minusSeconds(1200))
                );
                claims.notBeforeTime(
                        Date.from(now.minusSeconds(1200))
                );
                claims.expirationTime(
                        Date.from(now.minusSeconds(300))
                );
            }

            case NOT_YET_VALID -> {
                claims.notBeforeTime(
                        Date.from(now.plusSeconds(300))
                );
            }

            case WRONG_ISSUER -> claims.issuer(
                    "https://invalid-issuer.example.test"
            );

            case MISSING_ISSUER -> claims.claim("iss", null);

            case WRONG_AUDIENCE -> claims.audience(
                    List.of("invalid-audience")
            );

            case MISSING_AUDIENCE -> claims.claim("aud", null);

            case MISSING_SUBJECT -> claims.claim("sub", null);

            case INVALID_SUBJECT -> claims.subject("invalid-user-id");

            case MISSING_EXPIRATION -> claims.claim("exp", null);

            case MISSING_TENANT -> claims.claim("tenant_id", null);

            case INVALID_TENANT -> claims.claim(
                    "tenant_id",
                    "invalid-tenant-id"
            );

            case MISSING_ROLE -> claims.claim("role", null);

            case UNKNOWN_ROLE -> claims.claim("role", "ROOT_SUPERUSER");
        }

        return signToken(
                claims.build(),
                JWSAlgorithm.RS256,
                testPrivateKey()
        );
    }

    private void assertJwtRejected(
            String token
    ) throws Exception {

        mockMvc.perform(
                        get(PROTECTED_ENDPOINT)
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    private record LoginFixture(
            UUID tenantId,
            UUID userId,
            String email,
            String password
    ) {
    }
}
