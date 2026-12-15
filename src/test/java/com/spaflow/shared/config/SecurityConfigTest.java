package com.spaflow.shared.config;

import com.spaflow.booking.adapter.in.web.PublicBookingBearerTokenResolver;
import com.spaflow.booking.adapter.in.web.PublicBookingController;
import com.spaflow.booking.adapter.in.web.PublicBookingManagementController;
import com.spaflow.booking.application.usecase.*;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingActions;
import com.spaflow.customer.adapter.in.web.PublicCustomerVerificationController;
import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.identity.adapter.in.web.AuthController;
import com.spaflow.identity.adapter.in.web.CsrfController;
import com.spaflow.identity.application.port.in.RevokeRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.RotateRefreshTokenUseCase;
import com.spaflow.identity.application.port.in.TenantLoginUseCase;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.shared.security.*;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class SecurityConfigTest {

    private MockMvc mockMvc;

    private AnnotationConfigWebApplicationContext context;

    private PublicCustomerVerificationService verificationService;

    private CreatePublicBookingUseCase publicBookingUseCase;

    private GetPublicBookingUseCase getPublicBookingUseCase;

    private CancelPublicBookingUseCase cancelPublicBookingUseCase;

    private ReschedulePublicBookingUseCase reschedulePublicBookingUseCase;

    private FindPublicBookingRescheduleAvailabilityUseCase rescheduleAvailabilityUseCase;

    @AfterEach
    void tearDown() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void setUp() {

        context = new AnnotationConfigWebApplicationContext();

        context.setServletContext(
                new MockServletContext()
        );

        context.register(
                TestSecurityConfiguration.class
        );

        context.refresh();

        TenantLoginUseCase loginUseCase =
                mock(TenantLoginUseCase.class);

        RotateRefreshTokenUseCase rotateUseCase =
                mock(RotateRefreshTokenUseCase.class);

        RevokeRefreshSessionUseCase revokeUseCase =
                mock(RevokeRefreshSessionUseCase.class);

        RateLimitService rateLimitService =
                mock(RateLimitService.class);

        Clock clock = Clock.fixed(
                Instant.parse("2026-12-04T15:00:00Z"),
                ZoneOffset.UTC
        );

        AuthController authController =
                new AuthController(
                        loginUseCase,
                        rotateUseCase,
                        revokeUseCase,
                        clock,
                        new ClientIpResolver(),
                        rateLimitService
                );

        FilterChainProxy springSecurityFilterChain =
                context.getBean(
                        "springSecurityFilterChain",
                        FilterChainProxy.class
                );

        verificationService =
                mock(PublicCustomerVerificationService.class);

        PublicCustomerVerificationController verificationController =
                new PublicCustomerVerificationController(
                        verificationService
                );

        publicBookingUseCase =
                mock(CreatePublicBookingUseCase.class);

        PublicBookingController publicBookingController =
                new PublicBookingController(
                        publicBookingUseCase
                );

        getPublicBookingUseCase =
                mock(GetPublicBookingUseCase.class);

        cancelPublicBookingUseCase =
                mock(CancelPublicBookingUseCase.class);

        reschedulePublicBookingUseCase =
                mock(ReschedulePublicBookingUseCase.class);

        rescheduleAvailabilityUseCase =
                mock(
                        FindPublicBookingRescheduleAvailabilityUseCase.class
                );

        PublicBookingManagementController managementController =
                new PublicBookingManagementController(
                        getPublicBookingUseCase,
                        cancelPublicBookingUseCase,
                        new PublicBookingBearerTokenResolver(),
                        reschedulePublicBookingUseCase,
                        rescheduleAvailabilityUseCase
                );

        mockMvc = MockMvcBuilders
                .standaloneSetup(
                        authController,
                        new CsrfController(),
                        verificationController,
                        publicBookingController,
                        managementController
                )
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    void shouldRejectLoginWithoutCsrf() throws Exception {

        String request = """
                {
                    "email": "usuario@spaflow.test",
                    "password": "SenhaForte123!",
                    "tenantId": "%s"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowCsrfEndpoint() throws Exception {

        mockMvc.perform(
                        get("/api/v1/auth/csrf")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.headerName")
                        .value("X-XSRF-TOKEN"))
                .andExpect(jsonPath("$.token")
                        .isNotEmpty())
                .andExpect(cookie().exists("XSRF-TOKEN"));
    }

    @Test
    void shouldRejectRefreshWithoutCsrf() throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectLogoutWithoutCsrf() throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/logout")
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUnknownRoutes() throws Exception {

        mockMvc.perform(
                        get("/api/v1/private")
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowLogoutWithCsrf() throws Exception {

        // 1. Solicita um token CSRF real.
        MockHttpServletResponse csrfResponse = mockMvc.perform(
                        get("/api/v1/auth/csrf")
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        // 2. Extrai o token retornado pelo controller.
        ObjectMapper objectMapper = new ObjectMapper();

        JsonNode csrfBody = objectMapper.readTree(
                csrfResponse.getContentAsString()
        );

        String headerName = csrfBody
                .get("headerName")
                .stringValue();

        String csrfToken = csrfBody
                .get("token")
                .stringValue();

        // 3. Recupera o ‘cookie’ CSRF emitido pelo Spring Security.
        Cookie csrfCookie = csrfResponse.getCookie("XSRF-TOKEN");

        org.junit.jupiter.api.Assertions.assertNotNull(
                csrfCookie,
                "O cookie XSRF-TOKEN deveria ser emitido."
        );

        // 4. Envia o ‘token’ e o ‘cookie’ na mesma requisição.
        mockMvc.perform(
                        post("/api/v1/auth/logout")
                                .cookie(csrfCookie)
                                .header(headerName, csrfToken)
                )
                .andExpect(status().isNoContent())
                .andExpect(cookie().maxAge("spaflow_refresh", 0));
    }

    @Test
    void shouldRejectLoginWithInvalidCsrf() throws Exception {

        String request = """
                {
                    "email": "usuario@spaflow.test",
                    "password": "SenhaForte123!",
                    "tenantId": "%s"
                }
                """.formatted(UUID.randomUUID());

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .with(csrf().useInvalidToken())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowAnonymousOtpStartWithoutCsrf()
            throws Exception {

        when(verificationService.start(
                eq("spa-da-lu"),
                any()
        )).thenReturn(
                new PublicCustomerVerificationService.StartResult(
                        UUID.randomUUID(),
                        VerificationChannel.EMAIL,
                        Instant.now().plusSeconds(300)
                )
        );

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/customer-verifications")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "fullName": "Cliente Teste",
                                            "email": "cliente@example.com",
                                            "phone": "+5511999999999",
                                            "channel": "EMAIL"
                                        }
                                        """)
                )
                .andExpect(status().isAccepted());
    }

    @Test
    void shouldAllowAnonymousOtpVerifyWithoutCsrf()
            throws Exception {

        UUID verificationId = UUID.randomUUID();

        when(verificationService.verify(
                "spa-da-lu",
                verificationId,
                "001234"
        )).thenReturn(
                new PublicCustomerVerificationService.VerifyResult(
                        true,
                        "A".repeat(43),
                        Instant.now().plusSeconds(600)
                )
        );

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/customer-verifications/"
                                        + verificationId + "/verify"
                        )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"001234"}
                                        """)
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldAllowAnonymousOtpResendWithoutCsrf()
            throws Exception {

        UUID verificationId = UUID.randomUUID();

        when(verificationService.resend(
                "spa-da-lu",
                verificationId
        )).thenReturn(true);

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/customer-verifications/"
                                        + verificationId + "/resend"
                        )
                )
                .andExpect(status().isAccepted());
    }

    @Test
    void shouldRejectUnknownPublicPostRoute()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/unknown")
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(verificationService);
    }

    @Test
    void shouldAllowAnonymousPublicBookingWithoutCsrf()
            throws Exception {

        UUID key = UUID.randomUUID();

        UUID serviceId = UUID.randomUUID();

        UUID professionalId = UUID.randomUUID();

        UUID bookingId = UUID.randomUUID();

        Instant start = Instant.now().plusSeconds(86400);

        Booking booking = mock(Booking.class);

        when(booking.id()).thenReturn(bookingId);

        when(publicBookingUseCase.execute(
                eq("spa-da-lu"),
                eq(key),
                any(CreatePublicBookingUseCase.Command.class)
        )).thenReturn(
                new CreatePublicBookingUseCase.Result(
                        booking,
                        false
                )
        );

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/bookings")
                                .header("Idempotency-Key", key.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "verificationToken": "%s",
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s",
                                            "customerMessage": "Teste"
                                        }
                                        """.formatted(
                                        "A".repeat(43),
                                        serviceId,
                                        professionalId,
                                        start
                                ))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bookingId")
                        .value(bookingId.toString()))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(publicBookingUseCase).execute(
                eq("spa-da-lu"),
                eq(key),
                any(CreatePublicBookingUseCase.Command.class)
        );
    }

    @Test
    void shouldRejectAnonymousAdministrativeCustomerCreation()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/customers")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectPublicBookingWithoutIdempotencyKey()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "verificationToken": "%s",
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s"
                                        }
                                        """.formatted(
                                        "A".repeat(43),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        Instant.now().plusSeconds(86400)
                                ))
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(publicBookingUseCase);
    }

    @Test
    void shouldRejectInvalidPublicBookingIdempotencyKey()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/bookings")
                                .header(
                                        "Idempotency-Key",
                                        "invalid-key"
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "verificationToken": "%s",
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s"
                                        }
                                        """.formatted(
                                        "A".repeat(43),
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        Instant.now().plusSeconds(86400)
                                ))
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(publicBookingUseCase);
    }

    @Test
    void shouldRejectPublicBookingWithoutVerificationToken()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/public/spa-da-lu/bookings")
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s"
                                        }
                                        """.formatted(
                                        UUID.randomUUID(),
                                        UUID.randomUUID(),
                                        Instant.now().plusSeconds(86400)
                                ))
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(publicBookingUseCase);
    }

    @Test
    void shouldRejectAnonymousAdministrativeBookingCreation()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}")
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(publicBookingUseCase);
    }

    @Test
    void shouldRejectPublicBookingConsultationWithoutCredential()
            throws Exception {

        UUID bookingId = UUID.randomUUID();

        mockMvc.perform(
                        get(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + bookingId
                        )
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(getPublicBookingUseCase);

        verifyNoInteractions(publicBookingUseCase);
    }

    @Test
    void shouldAllowOpaqueBearerTokenOnManagementRoute()
            throws Exception {

        UUID bookingId = UUID.randomUUID();

        String token = "A".repeat(43);

        Instant start = Instant.now().plusSeconds(172800);

        when(getPublicBookingUseCase.execute(
                "spa-da-lu",
                bookingId,
                token
        )).thenReturn(
                new GetPublicBookingUseCase.Result(
                        bookingId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "Massagem Relaxante",
                        "Profissional Teste",
                        start,
                        start.plusSeconds(3600),
                        "America/Sao_Paulo",
                        BookingStatus.CONFIRMED,
                        1L,
                        new BigDecimal("180.00"),
                        null,
                        new PublicBookingActions(true, true)
                )
        );

        mockMvc.perform(
                        get(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + bookingId
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId")
                        .value(bookingId.toString()))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(getPublicBookingUseCase).execute(
                "spa-da-lu",
                bookingId,
                token
        );

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldRejectInvalidOpaqueCredential()
            throws Exception {

        UUID bookingId = UUID.randomUUID();

        String token = "A".repeat(43);

        when(getPublicBookingUseCase.execute(
                "spa-da-lu",
                bookingId,
                token
        )).thenThrow(
                new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Credencial inválida."
                )
        );

        mockMvc.perform(
                        get(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + bookingId
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());

        verify(getPublicBookingUseCase).execute(
                "spa-da-lu",
                bookingId,
                token
        );
    }

    @Test
    void shouldRejectJwtOnPublicManagementRoute()
            throws Exception {

        mockMvc.perform(
                        get(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + UUID.randomUUID()
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer header.payload.signature"
                                )
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(getPublicBookingUseCase);

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldRejectPublicCancellationWithoutCredential()
            throws Exception {

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + UUID.randomUUID()
                                        + "/cancel"
                        )
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(cancelPublicBookingUseCase);

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldRejectPublicRescheduleWithoutCredential()
            throws Exception {

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + UUID.randomUUID()
                                        + "/reschedule"
                        )
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "expectedStart": "2026-12-10T14:00:00Z",
                                            "expectedScheduleRevision": 0,
                                            "start": "2026-12-10T16:00:00Z"
                                        }
                                        """)
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(reschedulePublicBookingUseCase);

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldRejectJwtOnPublicRescheduleRoute()
            throws Exception {

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + UUID.randomUUID()
                                        + "/reschedule"
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer header.payload.signature"
                                )
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "expectedStart": "2026-12-10T14:00:00Z",
                                            "expectedScheduleRevision": 0,
                                            "start": "2026-12-10T16:00:00Z"
                                        }
                                        """)
                )
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(reschedulePublicBookingUseCase);

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldRejectPublicRescheduleWithoutIdempotencyKey()
            throws Exception {

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + UUID.randomUUID()
                                        + "/reschedule"
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + "A".repeat(43)
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "expectedStart": "2026-12-10T14:00:00Z",
                                            "expectedScheduleRevision": 0,
                                            "start": "2026-12-10T16:00:00Z"
                                        }
                                        """)
                )
                .andExpect(status().isBadRequest());

        verifyNoInteractions(reschedulePublicBookingUseCase);

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldAllowOpaqueBearerOnPublicRescheduleRoute()
            throws Exception {

        UUID bookingId = UUID.randomUUID();

        UUID key = UUID.randomUUID();

        String token = "A".repeat(43);

        Instant expectedStart = Instant.parse("2026-12-10T14:00:00Z");

        Instant newStart = Instant.parse("2026-12-10T16:00:00Z");

        Instant newEnd = newStart.plusSeconds(3600);

        String reason = "Alteração de horário";

        when(reschedulePublicBookingUseCase.execute(
                "spa-da-lu",
                bookingId,
                token,
                key,
                expectedStart,
                0L,
                newStart,
                reason
        )).thenReturn(
                new ReschedulePublicBookingUseCase.Result(
                        bookingId,
                        newStart,
                        newEnd,
                        BookingStatus.CONFIRMED,
                        1L,
                        new PublicBookingActions(true, true),
                        false
                )
        );

        mockMvc.perform(
                        post(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + bookingId
                                        + "/reschedule"
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                                .header(
                                        "Idempotency-Key",
                                        key.toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "expectedStart": "%s",
                                            "expectedScheduleRevision": 0,
                                            "start": "%s",
                                            "reason": "%s"
                                        }
                                        """.formatted(
                                        expectedStart,
                                        newStart,
                                        reason
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"))
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision").value(1))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));

        verify(reschedulePublicBookingUseCase).execute(
                "spa-da-lu",
                bookingId,
                token,
                key,
                expectedStart,
                0L,
                newStart,
                reason
        );

        verifyNoInteractions(
                context.getBean(JwtDecoder.class)
        );
    }

    @Test
    void shouldAllowOpaqueBearerOnRescheduleAvailabilityRoute() throws Exception {

        UUID bookingId = UUID.randomUUID();

        String token = "A".repeat(43);

        LocalDate date = LocalDate.of(2026, 12, 10);

        Instant currentStart =
                Instant.parse("2026-12-10T17:00:00Z");

        Instant currentEnd =
                currentStart.plusSeconds(3600);

        when(rescheduleAvailabilityUseCase.execute(
                "spa-da-lu",
                bookingId,
                token,
                date,
                date
        )).thenReturn(
                new FindPublicBookingRescheduleAvailabilityUseCase.Result(
                        bookingId,
                        0L,
                        currentStart,
                        currentEnd,
                        "America/Sao_Paulo",
                        60,
                        date,
                        date,
                        List.of(
                                new FindPublicBookingRescheduleAvailabilityUseCase.Day(
                                        date,
                                        List.of()
                                )
                        )
                )
        );

        mockMvc.perform(
                        get(
                                "/api/v1/public/spa-da-lu/bookings/"
                                        + bookingId
                                        + "/availability"
                        )
                                .param("from", date.toString())
                                .param("to", date.toString())
                                .header(
                                        "Authorization",
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(0))
                .andExpect(jsonPath("$.durationMinutes")
                        .value(60));

        verify(rescheduleAvailabilityUseCase).execute(
                "spa-da-lu",
                bookingId,
                token,
                date,
                date
        );
    }

    @Test
    void shouldRejectTenantSelectionWithoutCsrf()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/select-tenant")
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        """
                                                {
                                                    "selectionToken": "%s",
                                                    "tenantId": "%s"
                                                }
                                                """.formatted(
                                                "A".repeat(43),
                                                UUID.randomUUID()
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectTenantSelectionWithInvalidCsrf()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/select-tenant")
                                .with(csrf().useInvalidToken())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        """
                                                {
                                                    "selectionToken": "%s",
                                                    "tenantId": "%s"
                                                }
                                                """.formatted(
                                                "A".repeat(43),
                                                UUID.randomUUID()
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAllowTenantSelectionWithValidCsrf()
            throws Exception {

        MockHttpServletResponse csrfResponse =
                mockMvc.perform(
                                get("/api/v1/auth/csrf")
                        )
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse();

        ObjectMapper objectMapper =
                new ObjectMapper();

        JsonNode csrfBody =
                objectMapper.readTree(
                        csrfResponse.getContentAsString()
                );

        String headerName =
                csrfBody.get("headerName").stringValue();

        String csrfToken =
                csrfBody.get("token").stringValue();

        Cookie csrfCookie =
                csrfResponse.getCookie("XSRF-TOKEN");

        org.junit.jupiter.api.Assertions.assertNotNull(
                csrfCookie
        );

        // O HTTP 400 comprova que a requisição passou
        // pela segurança e chegou ao processamento do body.
        mockMvc.perform(
                        post("/api/v1/auth/select-tenant")
                                .cookie(csrfCookie)
                                .header(headerName, csrfToken)
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("{")
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectUnknownAuthenticationPostRoute()
            throws Exception {

        mockMvc.perform(
                        post("/api/v1/auth/unknown")
                                .with(csrf())
                )
                .andExpect(status().isForbidden());
    }

    @Configuration
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class TestSecurityConfiguration {

        @Bean
        JwtDecoder jwtDecoder() {
            return mock(JwtDecoder.class);
        }

        @Bean
        JwtRoleConverter jwtRoleConverter() {
            return mock(JwtRoleConverter.class);
        }

        @Bean
        PlatformAuthorizationService platformAuthorizationService() {
            return mock(PlatformAuthorizationService.class);
        }

        @Bean
        AdministrativeAuthorizationManager administrativeAuthorizationManager() {
            return new AdministrativeAuthorizationManager();
        }

        @Bean
        PlatformMonitoringAuthorizationManager platformMonitoringAuthorizationManager() {

            return new PlatformMonitoringAuthorizationManager(
                    mock(JdbcTemplate.class),
                    mock(PermissionAuthorizationService.class)
            );
        }
    }
}
