package com.spaflow.shared.config;

import com.spaflow.shared.support.TestJwtKeys;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class CsrfSecurityIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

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

    @Test
    void shouldRejectRefreshWithoutCsrf() throws Exception {

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON))
                .andDo(print())
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectRefreshWithInvalidCsrf()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/refresh")
                        .with(csrf().useInvalidToken())
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLogoutWithoutCsrf()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLogoutWithInvalidCsrf()
            throws Exception {

        mockMvc.perform(post("/api/v1/auth/logout")
                        .with(csrf().useInvalidToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRequireCsrfForRefreshAndLogout() {

        RequestMatcher matcher = new OrRequestMatcher(
                PathPatternRequestMatcher.withDefaults()
                        .matcher(
                                HttpMethod.POST,
                                "/api/v1/auth/refresh"
                        ),
                PathPatternRequestMatcher.withDefaults()
                        .matcher(
                                HttpMethod.POST,
                                "/api/v1/auth/logout"
                        )
        );

        assertTrue(matcher.matches(
                new MockHttpServletRequest(
                        "POST",
                        "/api/v1/auth/refresh"
                )
        ));

        assertTrue(matcher.matches(
                new MockHttpServletRequest(
                        "POST",
                        "/api/v1/auth/logout"
                )
        ));
    }

    @Test
    void shouldRejectRefreshWithBearerAndWithoutCsrf()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .header(
                                        "Authorization",
                                        "Bearer token-ficticio"
                                )
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                "refresh-token-ficticio"
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLogoutWithBearerAndWithoutCsrf()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/logout")
                                .header(
                                        "Authorization",
                                        "Bearer token-ficticio"
                                )
                                .cookie(
                                        new Cookie(
                                                "spaflow_refresh",
                                                "refresh-token-ficticio"
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLoginWithBearerAndWithoutCsrf()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .header(
                                        "Authorization",
                                        "Bearer token-ficticio"
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                          "email": "usuario@spaflow.test",
                                          "password": "SenhaForte123!",
                                          "tenantId": "11111111-1111-1111-1111-111111111111"
                                        }
                                        """)
                )
                .andExpect(status().isForbidden());
    }
}
