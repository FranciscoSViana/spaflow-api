package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.customer.application.usecase.OtpPayloadCryptoService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicBookingAccessVerificationControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private OtpPayloadCryptoService payloadCrypto;

    @Autowired
    private PublicBookingAccessTokenCryptoService tokenCrypto;

    private PublicBookingFixture booking;

    private String email;

    @BeforeEach
    void setUp() throws Exception {

        booking = createPublicBooking();

        email = booking.verificationId()
                + "@example.test";
    }

    @Test
    void shouldStartVerificationWithoutAuthentication()
            throws Exception {

        UUID verificationId = startVerification();

        assertThat(countVerifications(verificationId))
                .isEqualTo(1);

        assertThat(countNotifications(verificationId))
                .isEqualTo(1);
    }

    @Test
    void shouldReturnGenericResponseForIncorrectContact()
            throws Exception {

        String response = startRequest(
                baseUrl(),
                "incorrect@example.test"
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ))
                .andExpect(jsonPath("$.verificationId").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andExpect(jsonPath("$.channel").doesNotExist())
                .andExpect(jsonPath("$.contact").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID verificationId = extractVerificationId(response);

        assertThat(countVerifications(verificationId))
                .isZero();

        assertThat(countNotifications(verificationId))
                .isZero();
    }

    @Test
    void shouldReturnGenericResponseForUnknownBooking()
            throws Exception {

        String unknownUrl = url(
                booking.slug(),
                UUID.randomUUID()
        );

        String response = startRequest(
                unknownUrl,
                email
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ))
                .andExpect(jsonPath("$.verificationId").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID verificationId = extractVerificationId(response);

        assertThat(countVerifications(verificationId))
                .isZero();

        assertThat(countNotifications(verificationId))
                .isZero();
    }

    @Test
    void shouldIssueOpaqueAccessTokenAndPersistOnlyHash()
            throws Exception {

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        String response = verifyRequest(
                baseUrl(),
                verificationId,
                code
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String rawToken = mapper.readTree(response)
                .get("accessToken")
                .stringValue();

        assertThat(rawToken)
                .matches("[A-Za-z0-9_-]{43}");

        String storedHash = jdbc.queryForObject("""
                        SELECT token_hash
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(storedHash)
                .isEqualTo(tokenCrypto.hashToken(rawToken))
                .isNotEqualTo(rawToken);

        Boolean consumed = jdbc.queryForObject("""
                        SELECT consumed_at IS NOT NULL
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Boolean.class,
                booking.tenantId(),
                verificationId
        );

        assertThat(consumed).isTrue();

        assertThat(countTokens()).isEqualTo(1);
    }

    @Test
    void shouldCommitFailedAttemptBeforeReturningBadRequest()
            throws Exception {

        UUID verificationId = startVerification();

        String correctCode = readCode(verificationId);

        String incorrectCode =
                correctCode.equals("000000")
                        ? "111111"
                        : "000000";

        verifyRequest(
                baseUrl(),
                verificationId,
                incorrectCode
        )
                .andExpect(status().isBadRequest())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ));

        Integer attempts = jdbc.queryForObject("""
                        SELECT attempts
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );

        assertThat(attempts).isEqualTo(1);

        assertThat(countTokens()).isZero();
    }

    @Test
    void shouldRejectOtpReuse()
            throws Exception {

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        verifyRequest(
                baseUrl(),
                verificationId,
                code
        ).andExpect(status().isOk());

        verifyRequest(
                baseUrl(),
                verificationId,
                code
        ).andExpect(status().isBadRequest());

        assertThat(countTokens()).isEqualTo(1);
    }

    @Test
    void shouldRejectVerificationFromAnotherBooking()
            throws Exception {

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        verifyRequest(
                url(booking.slug(), UUID.randomUUID()),
                verificationId,
                code
        ).andExpect(status().isBadRequest());

        assertThat(countTokens()).isZero();

        verifyRequest(
                baseUrl(),
                verificationId,
                code
        ).andExpect(status().isOk());
    }

    @Test
    void shouldRejectVerificationFromAnotherTenant()
            throws Exception {

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        var otherTenant = createFixture();

        verifyRequest(
                url(
                        otherTenant.slug(),
                        booking.bookingId()
                ),
                verificationId,
                code
        ).andExpect(status().isBadRequest());

        assertThat(countTokens()).isZero();

        verifyRequest(
                baseUrl(),
                verificationId,
                code
        ).andExpect(status().isOk());
    }

    @Test
    void shouldReturnAcceptedForImmediateResend()
            throws Exception {

        UUID verificationId = startVerification();

        resendRequest(
                baseUrl(),
                verificationId,
                email
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ))
                .andExpect(content().string(""));

        assertThat(countNotifications(verificationId))
                .isEqualTo(1);
    }

    @Test
    void shouldReplaceOtpAfterCooldown()
            throws Exception {

        UUID verificationId = startVerification();

        String oldCode = readCode(verificationId);

        allowResend(verificationId);

        resendRequest(
                baseUrl(),
                verificationId,
                email
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ));

        String newCode = readCode(verificationId);

        assertThat(newCode).isNotEqualTo(oldCode);

        verifyRequest(
                baseUrl(),
                verificationId,
                oldCode
        ).andExpect(status().isBadRequest());

        verifyRequest(
                baseUrl(),
                verificationId,
                newCode
        ).andExpect(status().isOk());

        assertThat(countTokens()).isEqualTo(1);
    }

    @Test
    void shouldNotResendToIncorrectContact()
            throws Exception {

        UUID verificationId = startVerification();

        allowResend(verificationId);

        resendRequest(
                baseUrl(),
                verificationId,
                "incorrect@example.test"
        ).andExpect(status().isAccepted());

        assertThat(countNotifications(verificationId))
                .isEqualTo(1);
    }

    @Test
    void shouldRejectMalformedOtp()
            throws Exception {

        UUID verificationId = startVerification();

        verifyRequest(
                baseUrl(),
                verificationId,
                "abc"
        ).andExpect(status().isBadRequest());

        assertThat(countTokens()).isZero();
    }

    @Test
    void shouldRejectMissingContact()
            throws Exception {

        mvc.perform(
                post(baseUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isBadRequest());
    }

    private String baseUrl() {

        return url(
                booking.slug(),
                booking.bookingId()
        );
    }

    private String url(
            String slug,
            UUID bookingId
    ) {

        return "/api/v1/public/"
                + slug
                + "/bookings/"
                + bookingId
                + "/access-verifications";
    }

    private UUID startVerification()
            throws Exception {

        String response = startRequest(
                baseUrl(),
                email
        )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Cache-Control", "no-store"
                ))
                .andExpect(jsonPath("$.verificationId").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractVerificationId(response);
    }

    private UUID extractVerificationId(String response) {

        return UUID.fromString(
                mapper.readTree(response)
                        .get("verificationId")
                        .stringValue()
        );
    }

    private ResultActions startRequest(
            String url,
            String contact
    ) throws Exception {

        return mvc.perform(
                post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("contact", contact)
                        ))
        );
    }

    private ResultActions verifyRequest(
            String url,
            UUID verificationId,
            String code
    ) throws Exception {

        return mvc.perform(
                post(url + "/" + verificationId + "/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("code", code)
                        ))
        );
    }

    private ResultActions resendRequest(
            String url,
            UUID verificationId,
            String contact
    ) throws Exception {

        return mvc.perform(
                post(url + "/" + verificationId + "/resend")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(
                                Map.of("contact", contact)
                        ))
        );
    }

    private String readCode(UUID verificationId) {

        var payload = jdbc.queryForObject("""
                        SELECT id, encrypted_payload
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                (rs, rowNum) -> new EncryptedPayload(
                        rs.getObject("id", UUID.class),
                        rs.getString("encrypted_payload")
                ),
                booking.tenantId(),
                verificationId
        );

        assertThat(payload).isNotNull();

        String plaintext = payloadCrypto.decrypt(
                booking.tenantId(),
                payload.id(),
                payload.encrypted()
        );

        return plaintext.split("\n", 2)[0];
    }

    private void allowResend(UUID verificationId) {

        int updated = jdbc.update("""
                        UPDATE public_customer_verifications
                        SET created_at =
                                clock_timestamp() - INTERVAL '120 seconds',
                            last_sent_at =
                                clock_timestamp() - INTERVAL '61 seconds'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                booking.tenantId(),
                verificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private int countVerifications(UUID verificationId) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );
    }

    private int countNotifications(UUID verificationId) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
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

    private record EncryptedPayload(
            UUID id,
            String encrypted
    ) {

        @Override
        public String toString() {

            return "EncryptedPayload[REDACTED]";
        }
    }
}
