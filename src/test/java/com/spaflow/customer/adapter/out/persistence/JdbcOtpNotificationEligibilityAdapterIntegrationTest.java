package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@Transactional
@SpringBootTest(properties = {
        "spaflow.booking.expiration.enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcOtpNotificationEligibilityAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("spaflow_test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        TestJwtKeys.register(registry);
    }

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999999999";

    private static final String CODE_HASH =
            "a".repeat(64);

    private static final String NEW_CODE_HASH =
            "b".repeat(64);

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JdbcOtpNotificationEligibilityAdapter adapter;

    private UUID tenantId;
    private UUID verificationId;
    private UUID notificationId;
    private UUID claimToken;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();
        verificationId = UUID.randomUUID();
        notificationId = UUID.randomUUID();
        claimToken = UUID.randomUUID();

        createTenant();

        createVerification(
                VerificationChannel.EMAIL
        );

        createNotification(
                VerificationChannel.EMAIL
        );
    }

    private void createTenant() {

        jdbc.update(
                """
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                "Spa Teste",
                "spa-test-" + tenantId
        );
    }

    private void createVerification(
            VerificationChannel channel
    ) {

        jdbc.update(
                """
                        INSERT INTO public_customer_verifications (
                            id,
                            tenant_id,
                            full_name,
                            email,
                            phone,
                            verification_channel,
                            email_code_hash,
                            sms_code_hash,
                            expires_at,
                            created_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            clock_timestamp() + interval '5 minutes',
                            clock_timestamp() - interval '1 minute'
                        )
                        """,
                verificationId,
                tenantId,
                "Cliente Teste",
                EMAIL,
                PHONE,
                channel.name(),
                channel == VerificationChannel.EMAIL
                        ? CODE_HASH : null,
                channel == VerificationChannel.SMS
                        ? CODE_HASH : null
        );
    }

    private void createNotification(
            VerificationChannel channel
    ) {

        jdbc.update(
                """
                        INSERT INTO otp_notification_outbox (
                            id,
                            tenant_id,
                            verification_id,
                            channel,
                            encrypted_payload,
                            encryption_key_version,
                            status,
                            attempts,
                            claim_token,
                            locked_until,
                            expires_at
                        )
                        VALUES (
                            ?, ?, ?, ?,
                            'test-encrypted-payload',
                            'v1',
                            'PROCESSING',
                            1,
                            ?,
                            clock_timestamp() + interval '30 seconds',
                            clock_timestamp() + interval '5 minutes'
                        )
                        """,
                notificationId,
                tenantId,
                verificationId,
                channel.name(),
                claimToken
        );
    }

    private boolean isEligible() {

        return adapter.isEligible(
                notificationId,
                tenantId,
                verificationId,
                claimToken,
                VerificationChannel.EMAIL,
                CODE_HASH,
                EMAIL
        );
    }

    // CT01

    @Test
    void shouldAcceptValidEmailNotification() {

        assertTrue(isEligible());
    }

    // CT02

    @Test
    void shouldAcceptValidSmsNotification() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET verification_channel = 'SMS',
                            email_code_hash = NULL,
                            sms_code_hash = ?
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                CODE_HASH,
                tenantId,
                verificationId
        );

        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET channel = 'SMS'
                        WHERE id = ?
                        """,
                notificationId
        );

        assertTrue(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        verificationId,
                        claimToken,
                        VerificationChannel.SMS,
                        CODE_HASH,
                        PHONE
                )
        );
    }

    // CT03

    @Test
    void shouldRejectDifferentTenant() {

        assertFalse(
                adapter.isEligible(
                        notificationId,
                        UUID.randomUUID(),
                        verificationId,
                        claimToken,
                        VerificationChannel.EMAIL,
                        CODE_HASH,
                        EMAIL
                )
        );
    }

    // CT04

    @Test
    void shouldRejectDifferentVerificationId() {

        assertFalse(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        UUID.randomUUID(),
                        claimToken,
                        VerificationChannel.EMAIL,
                        CODE_HASH,
                        EMAIL
                )
        );
    }

    // CT05

    @Test
    void shouldRejectDifferentNotificationId() {

        assertFalse(
                adapter.isEligible(
                        UUID.randomUUID(),
                        tenantId,
                        verificationId,
                        claimToken,
                        VerificationChannel.EMAIL,
                        CODE_HASH,
                        EMAIL
                )
        );
    }

    // CT06

    @Test
    void shouldRejectInvalidClaimToken() {

        assertFalse(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        verificationId,
                        UUID.randomUUID(),
                        VerificationChannel.EMAIL,
                        CODE_HASH,
                        EMAIL
                )
        );
    }

    // CT07

    @Test
    void shouldRejectExpiredLease() {

        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET locked_until =
                            clock_timestamp() - interval '1 second'
                        WHERE id = ?
                        """,
                notificationId
        );

        assertFalse(isEligible());
    }

    // CT08

    @Test
    void shouldRejectExpiredNotification() {

        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET expires_at =
                            clock_timestamp() - interval '1 second'
                        WHERE id = ?
                        """,
                notificationId
        );

        assertFalse(isEligible());
    }

    // CT09

    @Test
    void shouldRejectExpiredVerification() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET expires_at =
                            clock_timestamp() - interval '1 second'
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantId,
                verificationId
        );

        assertFalse(isEligible());
    }

    // CT10

    @Test
    void shouldRejectConsumedVerification() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET email_verified_at = clock_timestamp(),
                            verification_token_hash = ?,
                            token_expires_at =
                                clock_timestamp() + interval '10 minutes',
                            consumed_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                "c".repeat(64),
                tenantId,
                verificationId
        );

        assertFalse(isEligible());
    }

    // CT11

    @Test
    void shouldRejectAlreadyVerifiedChallenge() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET email_verified_at = clock_timestamp(),
                            verification_token_hash = ?,
                            token_expires_at =
                                clock_timestamp() + interval '10 minutes'
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                "c".repeat(64),
                tenantId,
                verificationId
        );

        assertFalse(isEligible());
    }

    // CT12

    @Test
    void shouldRejectObsoleteCodeAfterResend() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET email_code_hash = ?,
                            resend_count = resend_count + 1,
                            last_sent_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                NEW_CODE_HASH,
                tenantId,
                verificationId
        );

        assertFalse(isEligible());

        assertTrue(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        verificationId,
                        claimToken,
                        VerificationChannel.EMAIL,
                        NEW_CODE_HASH,
                        EMAIL
                )
        );
    }

    // CT13

    @Test
    void shouldRejectDifferentDestination() {

        assertFalse(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        verificationId,
                        claimToken,
                        VerificationChannel.EMAIL,
                        CODE_HASH,
                        "outro@example.com"
                )
        );
    }

    // CT14

    @Test
    void shouldRejectDifferentChannel() {

        assertFalse(
                adapter.isEligible(
                        notificationId,
                        tenantId,
                        verificationId,
                        claimToken,
                        VerificationChannel.SMS,
                        CODE_HASH,
                        PHONE
                )
        );
    }

    // CT15

    @Test
    void shouldRejectExhaustedVerificationAttempts() {

        jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET attempts = 5
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantId,
                verificationId
        );

        assertFalse(isEligible());
    }

    // CT16

    @Test
    void shouldRejectCancelledNotification() {

        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = 'CANCELLED',
                            claim_token = NULL,
                            locked_until = NULL
                        WHERE id = ?
                        """,
                notificationId
        );

        assertFalse(isEligible());
    }
}
