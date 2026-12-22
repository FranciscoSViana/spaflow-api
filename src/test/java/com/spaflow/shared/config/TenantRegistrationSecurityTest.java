package com.spaflow.shared.config;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.adapter.in.web.TenantRegistrationController;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TenantRegistrationSecurityTest {

    private static final String BASE =
            "/api/v1/onboarding/establishments";

    private AnnotationConfigWebApplicationContext context;

    private TenantRegistrationUseCase useCase;

    private RateLimitService rateLimit;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {

        context =
                new AnnotationConfigWebApplicationContext();

        context.setServletContext(
                new MockServletContext()
        );

        context.register(
                SecurityConfigTest
                        .TestSecurityConfiguration.class
        );

        context.refresh();

        useCase =
                mock(TenantRegistrationUseCase.class);

        rateLimit =
                mock(RateLimitService.class);

        var controller =
                new TenantRegistrationController(
                        useCase,
                        rateLimit,
                        new ClientIpResolver()
                );

        mockMvc =
                MockMvcBuilders
                        .standaloneSetup(controller)
                        .addFilters(
                                context.getBean(
                                        "springSecurityFilterChain",
                                        FilterChainProxy.class
                                )
                        )
                        .build();
    }

    @AfterEach
    void tearDown() {

        if (context != null) {

            context.close();
        }
    }

    @Test
    void shouldAllowAnonymousRegistration()
            throws Exception {

        UUID registrationId =
                UUID.randomUUID();

        when(
                useCase.register(
                        any(UUID.class),
                        any(),
                        eq(true)
                )
        ).thenReturn(
                new TenantRegistrationUseCase.SubmissionResult(
                        registrationId,
                        false
                )
        );

        mockMvc.perform(

                post(BASE)

                        .header(
                                "Idempotency-Key",
                                UUID.randomUUID()
                        )

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .content("""
                                {
                                    "establishmentName": "Spa Teste",
                                    "requestedSlug": "spa-teste",
                                    "segment": "SPA",
                                    "ownerFullName": "Responsavel Teste",
                                    "ownerEmail": "owner@example.com",
                                    "phone": "+5511999999999",
                                    "city": "Sao Paulo",
                                    "state": "SP",
                                    "timezone": "America/Sao_Paulo",
                                    "termsVersion": "v1",
                                    "termsAccepted": true
                                }
                                """)

        ).andExpect(
                status().isAccepted()
        ).andExpect(
                jsonPath("$.registrationId")
                        .value(registrationId.toString())
        );

        verify(rateLimit).enforce(
                eq("ONBOARDING_REGISTER_IP"),
                anyString()
        );

        verify(rateLimit).enforce(
                "ONBOARDING_SEND_EMAIL",
                "owner@example.com"
        );
    }

    @Test
    void shouldAllowAnonymousEmailVerification()
            throws Exception {

        String token =
                "a".repeat(43);

        when(
                useCase.verifyEmail(token)
        ).thenReturn(true);

        mockMvc.perform(

                post(BASE + "/verify-email")

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .content("""
                                {"token":"%s"}
                                """.formatted(token))

        ).andExpect(
                status().isNoContent()
        );

        verify(useCase).verifyEmail(token);
    }

    @Test
    void shouldAllowAnonymousResend()
            throws Exception {

        UUID registrationId =
                UUID.randomUUID();

        mockMvc.perform(

                post(BASE + "/resend-verification")

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .content("""
                                {
                                    "registrationId":"%s",
                                    "ownerEmail":"owner@example.com"
                                }
                                """.formatted(registrationId))

        ).andExpect(
                status().isAccepted()
        );

        verify(useCase).resendVerification(
                registrationId,
                "owner@example.com"
        );
    }

    @Test
    void shouldRejectAnonymousListing()
            throws Exception {

        mockMvc.perform(get(BASE)).andExpect(status().isUnauthorized());

        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectUnknownOnboardingRoutes()
            throws Exception {

        mockMvc.perform(

                        post(BASE + "/approve")

                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(useCase);
    }

    @Test
    void shouldRejectInvalidVerificationToken()
            throws Exception {

        when(
                useCase.verifyEmail(anyString())
        ).thenReturn(false);

        mockMvc.perform(

                post(BASE + "/verify-email")

                        .contentType(
                                MediaType.APPLICATION_JSON
                        )

                        .content("""
                                {"token":"%s"}
                                """.formatted("a".repeat(43)))

        ).andExpect(
                status().isBadRequest()
        );
    }

    @Test
    void shouldRejectAnonymousPlatformRegistrationListing()
            throws Exception {

        mockMvc.perform(
                get("/api/v1/platform/registrations")
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAnonymousPlatformRegistrationApproval()
            throws Exception {

        mockMvc.perform(
                post(
                        "/api/v1/platform/registrations/"
                                + UUID.randomUUID()
                                + "/approve"
                )
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAnonymousPlatformRegistrationRejection()
            throws Exception {

        mockMvc.perform(
                post(
                        "/api/v1/platform/registrations/"
                                + UUID.randomUUID()
                                + "/reject"
                )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "reason": "Solicitação recusada"
                                }
                                """)
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAnonymousInvitationResend()
            throws Exception {

        mockMvc.perform(
                post(
                        "/api/v1/platform/registrations/"
                                + UUID.randomUUID()
                                + "/resend-invitation"
                )
        ).andExpect(status().isUnauthorized());
    }
}
