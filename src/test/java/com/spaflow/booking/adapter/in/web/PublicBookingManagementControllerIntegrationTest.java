package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.shared.config.RateLimitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.time.Instant;
import java.util.UUID;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicBookingManagementControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private RateLimitService rateLimit;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    @Autowired
    private BookingRescheduleHistoryRepositoryPort rescheduleHistory;

    private PublicBookingFixture booking;

    @BeforeEach
    void prepareBooking() throws Exception {

        booking = createPublicBooking();
    }

    @Test
    void shouldReturnAuthorizedBooking()
            throws Exception {

        String token = issueValidToken(booking);

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.serviceName")
                        .value("Massagem Relaxante"))
                .andExpect(jsonPath("$.professionalName")
                        .value("Profissional Teste"))
                .andExpect(jsonPath("$.price")
                        .value(150.00))
                .andExpect(jsonPath("$.currency")
                        .value("BRL"))
                .andExpect(jsonPath("$.timezone")
                        .value("America/Sao_Paulo"))
                .andExpect(jsonPath("$.scheduleRevision").value(0))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true))
                .andExpect(jsonPath("$.customerId")
                        .doesNotExist())
                .andExpect(jsonPath("$.tenantId")
                        .doesNotExist())
                .andExpect(jsonPath("$.email")
                        .doesNotExist())
                .andExpect(jsonPath("$.phone")
                        .doesNotExist())
                .andExpect(jsonPath("$.tokenHash")
                        .doesNotExist())
                .andExpect(jsonPath("$.accessToken")
                        .doesNotExist());
    }

    @Test
    void shouldRejectMissingCredential()
            throws Exception {

        mvc.perform(
                        get(path(booking))
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    @Test
    void shouldRejectUnknownCredential()
            throws Exception {

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + crypto.generateToken()
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectExpiredCredential()
            throws Exception {

        Instant now = Instant.now();

        String token = issueToken(
                booking,
                now.minusSeconds(120),
                now.minusSeconds(60),
                null
        );

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectRevokedCredential()
            throws Exception {

        Instant now = Instant.now();

        String token = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                now.minusSeconds(30)
        );

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectCredentialFromAnotherTenant()
            throws Exception {

        String token = issueValidToken(booking);

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        mvc.perform(
                        get(path(anotherBooking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectCredentialForAnotherBookingId()
            throws Exception {

        String token = issueValidToken(booking);

        mvc.perform(
                        get(
                                "/api/v1/public/"
                                        + booking.slug()
                                        + "/bookings/"
                                        + UUID.randomUUID()
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldAllowRepeatedConsultationWithValidCredential()
            throws Exception {

        String token = issueValidToken(booking);

        for (int i = 0; i < 2; i++) {

            mvc.perform(
                            get(path(booking))
                                    .header(
                                            HttpHeaders.AUTHORIZATION,
                                            "Bearer " + token
                                    )
                    )
                    .andExpect(status().isOk());
        }
    }

    @Test
    void shouldDisableActionsForCancelledBooking()
            throws Exception {

        jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CANCELLED',
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );

        String token = issueValidToken(booking);

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CANCELLED"))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(false))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false));
    }

    @Test
    void shouldRejectConsultationWhenPublicBookingIsDisabled()
            throws Exception {

        String token = issueValidToken(booking);

        jdbc.update(
                """
                        UPDATE tenant_settings
                        SET public_booking_enabled = FALSE
                        WHERE tenant_id = ?
                        """,
                booking.tenantId()
        );

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldEnforceReadIpLimitBeforeAuthorization()
            throws Exception {

        String ip = "192.0.2.100";

        int limit = rateLimitProperties.policies()
                .get("BOOKING_ACCESS_READ_IP")
                .limit();

        for (int i = 0; i < limit; i++) {

            rateLimit.enforce(
                    "BOOKING_ACCESS_READ_IP",
                    ip
            );
        }

        mvc.perform(
                        get(path(booking))
                                .with(request -> {
                                    request.setRemoteAddr(ip);
                                    return request;
                                })
                )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(
                        "Retry-After",
                        matchesPattern("[1-9][0-9]*")
                ))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    @Test
    void shouldEnforceReadLimitByAuthorizedBooking()
            throws Exception {

        String token = issueValidToken(booking);

        int limit = rateLimitProperties.policies()
                .get("BOOKING_ACCESS_READ_BOOKING")
                .limit();

        String subject = booking.tenantId()
                + ":"
                + booking.bookingId();

        for (int i = 0; i < limit; i++) {

            rateLimit.enforce(
                    "BOOKING_ACCESS_READ_BOOKING",
                    subject
            );
        }

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(
                        "Retry-After",
                        matchesPattern("[1-9][0-9]*")
                ))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    @Test
    void shouldNotConsumeBookingQuotaForInvalidCredential()
            throws Exception {

        String token = crypto.generateToken();

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());

        Long bookingCounters = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM rate_limit_counters
                        WHERE policy = 'BOOKING_ACCESS_READ_BOOKING'
                        """,
                Long.class
        );

        org.assertj.core.api.Assertions
                .assertThat(bookingCounters)
                .isZero();

        Long ipCounters = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM rate_limit_counters
                        WHERE policy = 'BOOKING_ACCESS_READ_IP'
                        """,
                Long.class
        );

        org.assertj.core.api.Assertions
                .assertThat(ipCounters)
                .isEqualTo(1L);
    }

    @Test
    void shouldIsolateReadQuotaBetweenBookings()
            throws Exception {

        String firstToken = issueValidToken(booking);

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        String secondToken = issueValidToken(
                anotherBooking
        );

        int limit = rateLimitProperties.policies()
                .get("BOOKING_ACCESS_READ_BOOKING")
                .limit();

        String subject = booking.tenantId()
                + ":"
                + booking.bookingId();

        for (int i = 0; i < limit; i++) {

            rateLimit.enforce(
                    "BOOKING_ACCESS_READ_BOOKING",
                    subject
            );
        }

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + firstToken
                                )
                )
                .andExpect(status().isTooManyRequests());

        mvc.perform(
                        get(path(anotherBooking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + secondToken
                                )
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldFailClosedWhenReadIpRateLimitIsUnavailable()
            throws Exception {

        String token = issueValidToken(booking);

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                ADD CONSTRAINT ck_test_read_ip_failure
                CHECK (policy <> 'BOOKING_ACCESS_READ_IP')
                """);

        try {

            mvc.perform(
                            get(path(booking))
                                    .header(
                                            HttpHeaders.AUTHORIZATION,
                                            "Bearer " + token
                                    )
                    )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            "Cache-Control",
                            "no-store"
                    ));

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters
                    DROP CONSTRAINT IF EXISTS
                        ck_test_read_ip_failure
                    """);
        }

        // Após recuperar a infraestrutura,
        // a mesma credencial deve continuar funcionando.
        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldFailClosedWhenBookingReadRateLimitIsUnavailable()
            throws Exception {

        String token = issueValidToken(booking);

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                ADD CONSTRAINT ck_test_booking_read_failure
                CHECK (
                    policy <> 'BOOKING_ACCESS_READ_BOOKING'
                )
                """);

        try {

            mvc.perform(
                            get(path(booking))
                                    .header(
                                            HttpHeaders.AUTHORIZATION,
                                            "Bearer " + token
                                    )
                    )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            "Cache-Control",
                            "no-store"
                    ));

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters
                    DROP CONSTRAINT IF EXISTS
                        ck_test_booking_read_failure
                    """);
        }

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk());
    }

    @Test
    void shouldReturnZeroReschedulesForNewBooking() {

        long count = rescheduleHistory.countByBookingId(
                booking.tenantId(),
                booking.bookingId()
        );

        org.assertj.core.api.Assertions
                .assertThat(count)
                .isZero();
    }

    @Test
    void shouldScopeRescheduleCountByTenantAndBooking() {

        long count = rescheduleHistory.countByBookingId(
                UUID.randomUUID(),
                booking.bookingId()
        );

        org.assertj.core.api.Assertions
                .assertThat(count)
                .isZero();
    }

    private String issueValidToken(
            PublicBookingFixture fixture
    ) {

        Instant now = Instant.now();

        return issueToken(
                fixture,
                now.minusSeconds(1),
                now.plusSeconds(1800),
                null
        );
    }

    private String issueToken(
            PublicBookingFixture fixture,
            Instant createdAt,
            Instant expiresAt,
            Instant revokedAt
    ) {

        String rawToken = crypto.generateToken();

        transactions.executeWithoutResult(status ->

                tokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                fixture.tenantId(),
                                fixture.bookingId(),
                                crypto.hashToken(rawToken),
                                createdAt,
                                expiresAt,
                                revokedAt
                        )
                )
        );

        return rawToken;
    }

    private String path(
            PublicBookingFixture fixture
    ) {

        return "/api/v1/public/"
                + fixture.slug()
                + "/bookings/"
                + fixture.bookingId();
    }
}
