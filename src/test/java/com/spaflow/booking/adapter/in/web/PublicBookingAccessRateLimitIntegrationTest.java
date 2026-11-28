package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {

        // Limites por IP
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_START_IP].limit=3",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_START_IP].window=PT1H",

        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_VERIFY_IP].limit=3",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_VERIFY_IP].window=PT1H",

        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESEND_IP].limit=3",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESEND_IP].window=PT1H",

        // Limite por agendamento
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_START_BOOKING].limit=2",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_START_BOOKING].window=PT1H",

        // Limites por desafio
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_VERIFY_CHALLENGE].limit=2",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_VERIFY_CHALLENGE].window=PT1H",

        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESEND_CHALLENGE].limit=2",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESEND_CHALLENGE].window=PT1H",

        // Limite específico por destinatário
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_SEND_TENANT_DESTINATION].limit=2",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_SEND_TENANT_DESTINATION].window=PT1H",

        // Limites compartilhados
        "spaflow.security.rate-limit.policies[OTP_SEND_TENANT_DESTINATION].limit=3",
        "spaflow.security.rate-limit.policies[OTP_SEND_TENANT_DESTINATION].window=PT1H",

        "spaflow.security.rate-limit.policies[OTP_SEND_GLOBAL_DESTINATION].limit=4",
        "spaflow.security.rate-limit.policies[OTP_SEND_GLOBAL_DESTINATION].window=PT1H"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PublicBookingAccessRateLimitIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final String IP = "192.0.2.10";

    @Autowired
    private RateLimitService rateLimit;

    private PublicBookingFixture booking;

    private String email;

    @BeforeEach
    void setUp() throws Exception {

        booking = createPublicBooking();

        email = booking.verificationId()
                + "@example.test";
    }

    // CT01
    @Test
    void shouldLimitStartRequestsByIp()
            throws Exception {

        for (int i = 0; i < 3; i++) {

            startRequest(
                    UUID.randomUUID(),
                    randomEmail(),
                    IP
            ).andExpect(status().isAccepted());
        }

        assertRateLimited(
                startRequest(
                        UUID.randomUUID(),
                        randomEmail(),
                        IP
                )
        );
    }

    // CT02
    @Test
    void shouldLimitVerifyRequestsByIp()
            throws Exception {

        for (int i = 0; i < 3; i++) {

            verifyRequest(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    "123456",
                    IP
            ).andExpect(status().isBadRequest());
        }

        assertRateLimited(
                verifyRequest(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "123456",
                        IP
                )
        );
    }

    // CT03
    @Test
    void shouldLimitResendRequestsByIp()
            throws Exception {

        for (int i = 0; i < 3; i++) {

            resendRequest(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    randomEmail(),
                    IP
            ).andExpect(status().isAccepted());
        }

        assertRateLimited(
                resendRequest(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        randomEmail(),
                        IP
                )
        );
    }

    // CT04
    @Test
    void shouldLimitStartRequestsByBooking()
            throws Exception {

        UUID bookingId = booking.bookingId();

        startRequest(
                bookingId,
                randomEmail(),
                "192.0.2.11"
        ).andExpect(status().isAccepted());

        startRequest(
                bookingId,
                randomEmail(),
                "192.0.2.12"
        ).andExpect(status().isAccepted());

        assertRateLimited(
                startRequest(
                        bookingId,
                        email,
                        "192.0.2.13"
                )
        );

        assertThat(countManagementVerifications())
                .isZero();

        assertThat(countManagementNotifications())
                .isZero();
    }

    // CT05
    @Test
    void shouldLimitVerificationByChallenge()
            throws Exception {

        UUID verificationId = startRealVerification();

        String incorrectCode = findIncorrectCode(
                verificationId
        );

        verifyRequest(
                booking.bookingId(),
                verificationId,
                incorrectCode,
                "192.0.2.11"
        ).andExpect(status().isBadRequest());

        verifyRequest(
                booking.bookingId(),
                verificationId,
                incorrectCode,
                "192.0.2.12"
        ).andExpect(status().isBadRequest());

        assertRateLimited(
                verifyRequest(
                        booking.bookingId(),
                        verificationId,
                        incorrectCode,
                        "192.0.2.13"
                )
        );

        Integer attempts = jdbc.queryForObject("""
                        SELECT attempts
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );

        assertThat(attempts).isEqualTo(2);

        assertThat(countTokens()).isZero();
    }

    // CT06
    @Test
    void shouldLimitResendRequestsByChallenge()
            throws Exception {

        UUID verificationId = startRealVerification();

        resendRequest(
                booking.bookingId(),
                verificationId,
                randomEmail(),
                "192.0.2.11"
        ).andExpect(status().isAccepted());

        resendRequest(
                booking.bookingId(),
                verificationId,
                randomEmail(),
                "192.0.2.12"
        ).andExpect(status().isAccepted());

        assertRateLimited(
                resendRequest(
                        booking.bookingId(),
                        verificationId,
                        email,
                        "192.0.2.13"
                )
        );

        assertThat(countManagementNotifications())
                .isEqualTo(1);

        Integer resendCount = jdbc.queryForObject("""
                        SELECT resend_count
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );

        assertThat(resendCount).isZero();
    }

    // CT07
    @Test
    void shouldLimitRequestsByNormalizedDestination()
            throws Exception {

        startRequest(
                UUID.randomUUID(),
                email.toUpperCase(java.util.Locale.ROOT),
                "192.0.2.11"
        ).andExpect(status().isAccepted());

        startRequest(
                UUID.randomUUID(),
                " " + email + " ",
                "192.0.2.12"
        ).andExpect(status().isAccepted());

        assertRateLimited(
                startRequest(
                        booking.bookingId(),
                        email,
                        "192.0.2.13"
                )
        );

        assertThat(countManagementVerifications())
                .isZero();

        assertThat(countManagementNotifications())
                .isZero();
    }

    // CT08
    @Test
    void shouldRespectSharedTenantDestinationLimit()
            throws Exception {

        String subject = booking.tenantId()
                + ":EMAIL:"
                + email;

        for (int i = 0; i < 3; i++) {

            rateLimit.enforce(
                    "OTP_SEND_TENANT_DESTINATION",
                    subject
            );
        }

        assertRateLimited(
                startRequest(
                        booking.bookingId(),
                        email,
                        IP
                )
        );

        assertThat(countManagementVerifications())
                .isZero();

        assertThat(countManagementNotifications())
                .isZero();
    }

    // CT09
    @Test
    void shouldRespectSharedGlobalDestinationLimit()
            throws Exception {

        String subject = "EMAIL:" + email;

        for (int i = 0; i < 4; i++) {

            rateLimit.enforce(
                    "OTP_SEND_GLOBAL_DESTINATION",
                    subject
            );
        }

        assertRateLimited(
                startRequest(
                        booking.bookingId(),
                        email,
                        IP
                )
        );

        assertThat(countManagementVerifications())
                .isZero();

        assertThat(countManagementNotifications())
                .isZero();
    }

    // CT10
    @Test
    void shouldIgnoreForgedForwardedHeaders()
            throws Exception {

        for (int i = 1; i <= 3; i++) {

            forwardedStartRequest(
                    "198.51.100." + i
            ).andExpect(status().isAccepted());
        }

        assertRateLimited(
                forwardedStartRequest(
                        "198.51.100.99"
                )
        );
    }

    // CT11
    @Test
    void shouldAllowDifferentIpWhenOnlyIpLimitIsExceeded()
            throws Exception {

        for (int i = 0; i < 3; i++) {

            startRequest(
                    UUID.randomUUID(),
                    randomEmail(),
                    IP
            ).andExpect(status().isAccepted());
        }

        assertRateLimited(
                startRequest(
                        UUID.randomUUID(),
                        randomEmail(),
                        IP
                )
        );

        startRequest(
                UUID.randomUUID(),
                randomEmail(),
                "192.0.2.20"
        ).andExpect(status().isAccepted());
    }

    // CT12
    @Test
    void shouldFailClosedWhenRateLimitStorageIsUnavailable()
            throws Exception {

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                RENAME TO rate_limit_counters_unavailable_test
                """);

        try {

            startRequest(
                    booking.bookingId(),
                    email,
                    IP
            )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            "Cache-Control",
                            "no-store"
                    ))
                    .andExpect(jsonPath("$.code")
                            .value("RATE_LIMIT_UNAVAILABLE"));

            assertThat(countManagementVerifications())
                    .isZero();

            assertThat(countManagementNotifications())
                    .isZero();

            assertThat(countTokens())
                    .isZero();

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters_unavailable_test
                    RENAME TO rate_limit_counters
                    """);
        }

        startRealVerification();

        assertThat(countManagementVerifications())
                .isEqualTo(1);

        assertThat(countManagementNotifications())
                .isEqualTo(1);
    }

    private UUID startRealVerification()
            throws Exception {

        String response = startRequest(
                booking.bookingId(),
                email,
                IP
        )
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID verificationId = UUID.fromString(
                mapper.readTree(response)
                        .get("verificationId")
                        .stringValue()
        );

        assertThat(countManagementVerifications())
                .isEqualTo(1);

        return verificationId;
    }

    private String findIncorrectCode(
            UUID verificationId
    ) {

        String storedHash = jdbc.queryForObject("""
                        SELECT email_code_hash
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                String.class,
                booking.tenantId(),
                verificationId
        );

        assertThat(storedHash).isNotNull();

        boolean zeroCodeMatches = otpCrypto.hashCode(
                booking.tenantId(),
                verificationId,
                "EMAIL",
                "000000"
        ).equals(storedHash);

        return zeroCodeMatches
                ? "111111"
                : "000000";
    }

    private ResultActions startRequest(
            UUID bookingId,
            String contact,
            String ip
    ) throws Exception {

        return mvc.perform(
                post(baseUrl(bookingId))
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("contact", contact)
                        ))
        );
    }

    private ResultActions verifyRequest(
            UUID bookingId,
            UUID verificationId,
            String code,
            String ip
    ) throws Exception {

        return mvc.perform(
                post(baseUrl(bookingId)
                        + "/"
                        + verificationId
                        + "/verify")
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("code", code)
                        ))
        );
    }

    private ResultActions resendRequest(
            UUID bookingId,
            UUID verificationId,
            String contact,
            String ip
    ) throws Exception {

        return mvc.perform(
                post(baseUrl(bookingId)
                        + "/"
                        + verificationId
                        + "/resend")
                        .with(request -> {
                            request.setRemoteAddr(ip);
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("contact", contact)
                        ))
        );
    }

    private ResultActions forwardedStartRequest(
            String forgedIp
    ) throws Exception {

        return mvc.perform(
                post(baseUrl(UUID.randomUUID()))
                        .with(request -> {
                            request.setRemoteAddr(IP);
                            return request;
                        })
                        .header(
                                "X-Forwarded-For",
                                forgedIp
                        )
                        .header(
                                "X-Real-IP",
                                forgedIp
                        )
                        .header(
                                "Forwarded",
                                "for=" + forgedIp
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("contact", randomEmail())
                        ))
        );
    }

    private void assertRateLimited(
            ResultActions result
    ) throws Exception {

        result
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.code")
                        .value("RATE_LIMIT_EXCEEDED"))
                .andExpect(response -> {

                    String retryAfter = response
                            .getResponse()
                            .getHeader("Retry-After");

                    assertThat(retryAfter)
                            .isNotBlank()
                            .matches("[0-9]+");

                    assertThat(Long.parseLong(retryAfter))
                            .isBetween(1L, 3600L);
                });
    }

    private String baseUrl(UUID bookingId) {

        return "/api/v1/public/"
                + booking.slug()
                + "/bookings/"
                + bookingId
                + "/access-verifications";
    }

    private String randomEmail() {

        return UUID.randomUUID()
                + "@example.test";
    }

    private int countManagementVerifications() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private int countManagementNotifications() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox o
                        INNER JOIN public_customer_verifications v
                            ON v.tenant_id = o.tenant_id
                           AND v.id = o.verification_id
                        WHERE v.tenant_id = ?
                          AND v.booking_id = ?
                          AND v.purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private int countTokens() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }
}
