package com.spaflow.shared.config;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class CustomerSecurityFilterChainIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void properties(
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
    private Filter springSecurityFilterChain;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {

        mvc = MockMvcBuilders
                .webAppContextSetup(applicationContext)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/customer/auth/register",
            "/api/v1/customer/auth/login",
            "/api/v1/customer/auth/verify-email",
            "/api/v1/customer/auth/resend-verification",
            "/api/v1/customer/auth/forgot-password",
            "/api/v1/customer/auth/reset-password",
            "/api/v1/customer/auth/refresh",
            "/api/v1/customer/auth/logout"
    })
    void shouldRequireCsrfForCustomerAuthentication(
            String endpoint
    ) throws Exception {

        mvc.perform(
                post(endpoint)
                        .secure(true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(
                status().isForbidden()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/customer/me",
            "/api/v1/customer/spas",
            "/api/v1/customer/bookings",
            "/api/v1/customer/payments"
    })
    void shouldRequireAuthenticationForCustomerPortal(
            String endpoint
    ) throws Exception {

        mvc.perform(
                get(endpoint)
                        .secure(true)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/customers",
            "/api/v1/services",
            "/api/v1/professionals",
            "/api/v1/bookings",
            "/api/v1/financial/receivables",
            "/api/v1/financial/expenses",
            "/api/v1/notifications",
            "/api/v1/dashboard/operational",
            "/api/v1/reports/bookings",
            "/api/v1/admin/tenants"
    })
    void shouldRequireAuthenticationForAdministrativeEndpoints(
            String endpoint
    ) throws Exception {

        mvc.perform(
                get(endpoint)
                        .secure(true)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectAnonymousCustomerLinkRequest()
            throws Exception {

        mvc.perform(
                post("/api/v1/customer/link-requests")
                        .secure(true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "spaSlug": "spa-da-lu"
                                }
                                """)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectAnonymousAdministrativeReview()
            throws Exception {

        mvc.perform(
                post(
                        "/api/v1/customers/link-requests/"
                                + "00000000-0000-0000-0000-000000000001"
                                + "/approve"
                )
                        .secure(true)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "customerId":
                                  "00000000-0000-0000-0000-000000000002"
                                }
                                """)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldExposeCsrfEndpoint()
            throws Exception {

        mvc.perform(
                        get("/api/v1/auth/csrf")
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName").isNotEmpty())
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void shouldPreservePublicHealthEndpoint()
            throws Exception {

        mvc.perform(
                        get("/actuator/health")
                                .secure(true)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void shouldRejectInvalidCustomerBearerToken()
            throws Exception {

        mvc.perform(
                get("/api/v1/customer/me")
                        .secure(true)
                        .header(
                                "Authorization",
                                "Bearer invalid-token"
                        )
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectInvalidAdministrativeBearerToken()
            throws Exception {

        mvc.perform(
                get("/api/v1/customers")
                        .secure(true)
                        .header(
                                "Authorization",
                                "Bearer invalid-token"
                        )
        ).andExpect(
                status().isUnauthorized()
        );
    }
}
