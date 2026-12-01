package com.spaflow.identity.integration;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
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

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

    private record LoginFixture(
            UUID tenantId,
            UUID userId,
            String email,
            String password
    ) {
    }
}
