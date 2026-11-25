package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import com.spaflow.customer.application.port.out.OtpNotificationDispatchPort;
import com.spaflow.customer.application.port.out.OtpNotificationEligibilityPort;
import com.spaflow.customer.application.port.out.OtpNotificationPort;
import com.spaflow.customer.domain.model.OtpNotification;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpNotificationWorkerTest {

    private static final Duration LEASE =
            Duration.ofSeconds(30);

    private static final String CODE = "123456";

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999999999";

    @Mock
    private OtpNotificationDispatchPort dispatch;

    @Mock
    private OtpNotificationEligibilityPort eligibility;

    @Mock
    private OtpNotificationPort notifications;

    @Mock
    private OtpNotification notification;

    private OtpPayloadCryptoService payloadCrypto;

    private OtpCryptoService otpCrypto;

    private OtpNotificationWorker worker;

    private UUID notificationId;
    private UUID tenantId;
    private UUID verificationId;
    private UUID claimToken;

    @BeforeEach
    void setUp() {

        notificationId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        verificationId = UUID.randomUUID();
        claimToken = UUID.randomUUID();

        payloadCrypto = new OtpPayloadCryptoService(
                generateKey(),
                "v1"
        );

        otpCrypto = new OtpCryptoService(
                generateKey()
        );

        OtpNotificationBackoffPolicy backoff =
                new OtpNotificationBackoffPolicy(
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(60)
                );

        worker = new OtpNotificationWorker(
                dispatch,
                eligibility,
                notifications,
                payloadCrypto,
                otpCrypto,
                backoff,
                LEASE
        );
    }

    private String generateKey() {

        byte[] key = new byte[32];

        new SecureRandom().nextBytes(key);

        return Base64.getEncoder()
                .encodeToString(key);
    }

    private void prepareClaim() {

        when(notification.id())
                .thenReturn(notificationId);

        when(notification.claimToken())
                .thenReturn(claimToken);

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of(notification));
    }

    private void preparePayload(String plaintext) {

        when(notification.encryptionKeyVersion())
                .thenReturn("v1");

        when(notification.tenantId())
                .thenReturn(tenantId);

        String encrypted = payloadCrypto.encrypt(
                tenantId,
                notificationId,
                plaintext
        );

        when(notification.encryptedPayload())
                .thenReturn(encrypted);
    }

    private void prepareEligibleNotification(
            VerificationChannel channel,
            String destination,
            boolean eligible
    ) {

        prepareClaim();

        preparePayload(CODE + "\n" + destination);

        when(notification.verificationId())
                .thenReturn(verificationId);

        when(notification.channel())
                .thenReturn(channel);

        String hash = otpCrypto.hashCode(
                tenantId,
                verificationId,
                channel.name(),
                CODE
        );

        when(eligibility.isEligible(
                notificationId,
                tenantId,
                verificationId,
                claimToken,
                channel,
                hash,
                destination
        )).thenReturn(eligible);
    }

    // CT01

    @Test
    void shouldNotSendWhenOutboxIsEmpty() {

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of());

        worker.process();

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT02

    @Test
    void shouldSendValidEmailNotification() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        when(dispatch.markSent(
                notificationId,
                claimToken
        )).thenReturn(true);

        worker.process();

        verify(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verify(dispatch).markSent(
                notificationId,
                claimToken
        );
    }

    // CT03

    @Test
    void shouldSendValidSmsNotification() {

        prepareEligibleNotification(
                VerificationChannel.SMS,
                PHONE,
                true
        );

        when(dispatch.markSent(
                notificationId,
                claimToken
        )).thenReturn(true);

        worker.process();

        verify(notifications).send(
                VerificationChannel.SMS,
                PHONE,
                CODE
        );

        verify(dispatch).markSent(
                notificationId,
                claimToken
        );
    }

    // CT04

    @Test
    void shouldCancelExpiredNotification() {

        prepareClaim();

        when(notification.isExpired(any(Instant.class)))
                .thenReturn(true);

        worker.process();

        verify(dispatch).markCancelled(
                notificationId,
                claimToken,
                "OTP_EXPIRED"
        );

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT05

    @Test
    void shouldRejectUnsupportedKeyVersion() {

        prepareClaim();

        when(notification.encryptionKeyVersion())
                .thenReturn("v2");

        worker.process();

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "UNSUPPORTED_KEY_VERSION"
        );

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT06

    @Test
    void shouldRejectTamperedPayload() {

        prepareClaim();

        when(notification.encryptionKeyVersion())
                .thenReturn("v1");

        when(notification.tenantId())
                .thenReturn(tenantId);

        String encrypted = payloadCrypto.encrypt(
                tenantId,
                notificationId,
                CODE + "\n" + EMAIL
        );

        byte[] bytes = Base64.getDecoder()
                .decode(encrypted);

        // Adultera um byte do ciphertext/tag.
        bytes[bytes.length - 1] ^= 1;

        String tampered = Base64.getEncoder()
                .encodeToString(bytes);

        when(notification.encryptedPayload())
                .thenReturn(tampered);

        worker.process();

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "DECRYPTION_FAILED"
        );

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT07

    @Test
    void shouldRejectInvalidPayloadFormat() {

        prepareClaim();

        preparePayload("invalid-code\n" + EMAIL);

        worker.process();

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "INVALID_PAYLOAD"
        );

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT08

    @Test
    void shouldCancelIneligibleNotification() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                false
        );

        worker.process();

        verify(dispatch).markCancelled(
                notificationId,
                claimToken,
                "OTP_NOT_ELIGIBLE"
        );

        verifyNoInteractions(notifications);
    }

    // CT09

    // CT09

    @Test
    void shouldScheduleRetryWhenProviderFails() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        when(notification.hasRemainingAttempts())
                .thenReturn(true);

        when(notification.attempts())
                .thenReturn(1);

        when(notification.expiresAt())
                .thenReturn(
                        Instant.now().plusSeconds(300)
                );

        doThrow(new IllegalStateException(
                "Provider unavailable"
        )).when(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        when(dispatch.scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                any(Instant.class),
                eq("PROVIDER_ERROR")
        )).thenReturn(true);

        Instant before = Instant.now();

        worker.process();

        Instant after = Instant.now();

        verify(dispatch).scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                argThat((Instant nextAttempt) ->
                        !nextAttempt.isBefore(
                                before.plusSeconds(5)
                        )
                                && !nextAttempt.isAfter(
                                after.plusSeconds(5)
                        )
                ),
                eq("PROVIDER_ERROR")
        );

        verify(dispatch, never()).markSent(
                any(UUID.class),
                any(UUID.class)
        );

        verify(dispatch, never()).markFailed(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).markCancelled(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );
    }

    // CT10

    @Test
    void shouldFailWhenAttemptsAreExhausted() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        when(notification.hasRemainingAttempts())
                .thenReturn(false);

        doThrow(new IllegalStateException(
                "Provider unavailable"
        )).when(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        worker.process();

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "PROVIDER_ERROR"
        );

        verify(dispatch, never()).scheduleRetry(
                any(UUID.class),
                any(UUID.class),
                any(Instant.class),
                anyString()
        );
    }

    // CT11

    @Test
    void shouldNotOverwriteStateWhenClaimIsLost() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        when(dispatch.markSent(
                notificationId,
                claimToken
        )).thenReturn(false);

        worker.process();

        verify(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verify(dispatch).markSent(
                notificationId,
                claimToken
        );

        verify(dispatch, never()).markFailed(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).markCancelled(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).scheduleRetry(
                any(UUID.class),
                any(UUID.class),
                any(Instant.class),
                anyString()
        );
    }

    // CT12

    @Test
    void shouldRecoverAndCancelBeforeClaiming() {

        when(dispatch.claim(1, LEASE))
                .thenReturn(List.of());

        worker.process();

        InOrder order = inOrder(dispatch);

        order.verify(dispatch)
                .recoverExpiredClaims();

        order.verify(dispatch)
                .cancelExpiredNotifications();

        order.verify(dispatch)
                .claim(1, LEASE);

        verifyNoInteractions(notifications);
    }

    // CT13

    @Test
    void shouldFailImmediatelyOnPermanentEmailFailure() {

        prepareProviderFailure(
                VerificationChannel.EMAIL,
                EMAIL,
                NotificationProviderException.permanentFailure(
                        "EMAIL_AUTH_FAILED"
                )
        );

        when(dispatch.markFailed(
                notificationId,
                claimToken,
                "EMAIL_AUTH_FAILED"
        )).thenReturn(true);

        worker.process();

        verify(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "EMAIL_AUTH_FAILED"
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotCancelled();
    }

    // CT14

    @Test
    void shouldFailImmediatelyOnPermanentSmsFailure() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.permanentFailure(
                        "SMS_INVALID_REQUEST"
                )
        );

        when(dispatch.markFailed(
                notificationId,
                claimToken,
                "SMS_INVALID_REQUEST"
        )).thenReturn(true);

        worker.process();

        verify(notifications).send(
                VerificationChannel.SMS,
                PHONE,
                CODE
        );

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "SMS_INVALID_REQUEST"
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotCancelled();
    }

    // CT15

    @Test
    void shouldUseBackoffWhenProviderDoesNotDefineRetryAfter() {

        prepareProviderFailure(
                VerificationChannel.EMAIL,
                EMAIL,
                NotificationProviderException.transientFailure(
                        "EMAIL_TIMEOUT"
                )
        );

        prepareRetry(
                2,
                Duration.ofMinutes(5)
        );

        when(dispatch.scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                any(Instant.class),
                eq("EMAIL_TIMEOUT")
        )).thenReturn(true);

        Instant before = Instant.now();

        worker.process();

        Instant after = Instant.now();

        verifyScheduledRetry(
                before,
                after,
                Duration.ofSeconds(10),
                "EMAIL_TIMEOUT"
        );

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();

        verifyNotCancelled();
    }

    // CT16

    @Test
    void shouldRespectRetryAfterWhenGreaterThanBackoff() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.transientFailure(
                        "SMS_RATE_LIMITED",
                        Duration.ofSeconds(30)
                )
        );

        prepareRetry(
                1,
                Duration.ofMinutes(5)
        );

        when(dispatch.scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                any(Instant.class),
                eq("SMS_RATE_LIMITED")
        )).thenReturn(true);

        Instant before = Instant.now();

        worker.process();

        Instant after = Instant.now();

        verifyScheduledRetry(
                before,
                after,
                Duration.ofSeconds(30),
                "SMS_RATE_LIMITED"
        );

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();

        verifyNotCancelled();
    }

    // CT17

    @Test
    void shouldPreserveBackoffWhenGreaterThanRetryAfter() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.transientFailure(
                        "SMS_RATE_LIMITED",
                        Duration.ofSeconds(3)
                )
        );

        prepareRetry(
                3,
                Duration.ofMinutes(5)
        );

        when(dispatch.scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                any(Instant.class),
                eq("SMS_RATE_LIMITED")
        )).thenReturn(true);

        Instant before = Instant.now();

        worker.process();

        Instant after = Instant.now();

        verifyScheduledRetry(
                before,
                after,
                Duration.ofSeconds(20),
                "SMS_RATE_LIMITED"
        );

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();

        verifyNotCancelled();
    }

    // CT18

    @Test
    void shouldCancelWhenRetryAfterExceedsOtpExpiration() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.transientFailure(
                        "SMS_RATE_LIMITED",
                        Duration.ofSeconds(60)
                )
        );

        prepareRetry(
                1,
                Duration.ofSeconds(15)
        );

        when(dispatch.markCancelled(
                notificationId,
                claimToken,
                "OTP_RETRY_EXCEEDS_EXPIRATION"
        )).thenReturn(true);

        worker.process();

        verify(dispatch).markCancelled(
                notificationId,
                claimToken,
                "OTP_RETRY_EXCEEDS_EXPIRATION"
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();
    }

    // CT19

    @Test
    void shouldFailOnTransientFailureWhenAttemptsAreExhausted() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.transientFailure(
                        "SMS_RATE_LIMITED",
                        Duration.ofSeconds(10)
                )
        );

        when(notification.hasRemainingAttempts())
                .thenReturn(false);

        when(dispatch.markFailed(
                notificationId,
                claimToken,
                "SMS_RATE_LIMITED"
        )).thenReturn(true);

        worker.process();

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "SMS_RATE_LIMITED"
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotCancelled();
    }

    // CT20

    @Test
    void shouldNotOverwriteStateWhenRetryClaimIsLost() {

        prepareProviderFailure(
                VerificationChannel.SMS,
                PHONE,
                NotificationProviderException.transientFailure(
                        "SMS_RATE_LIMITED",
                        Duration.ofSeconds(10)
                )
        );

        prepareRetry(
                1,
                Duration.ofMinutes(5)
        );

        when(dispatch.scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                any(Instant.class),
                eq("SMS_RATE_LIMITED")
        )).thenReturn(false);

        Instant before = Instant.now();

        worker.process();

        Instant after = Instant.now();

        verifyScheduledRetry(
                before,
                after,
                Duration.ofSeconds(10),
                "SMS_RATE_LIMITED"
        );

        verify(notifications, times(1)).send(
                VerificationChannel.SMS,
                PHONE,
                CODE
        );

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();

        verifyNotCancelled();
    }

    // CT21

    @Test
    void shouldNotOverwriteStateWhenPermanentFailureClaimIsLost() {

        prepareProviderFailure(
                VerificationChannel.EMAIL,
                EMAIL,
                NotificationProviderException.permanentFailure(
                        "EMAIL_SMTP_REJECTED"
                )
        );

        when(dispatch.markFailed(
                notificationId,
                claimToken,
                "EMAIL_SMTP_REJECTED"
        )).thenReturn(false);

        worker.process();

        verify(dispatch, times(1)).markFailed(
                notificationId,
                claimToken,
                "EMAIL_SMTP_REJECTED"
        );

        verify(notifications, times(1)).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotCancelled();
    }

    // CT22

    @Test
    void shouldCancelWhenOtpExpiresDuringProviderFailure() {

        prepareProviderFailure(
                VerificationChannel.EMAIL,
                EMAIL,
                NotificationProviderException.transientFailure(
                        "EMAIL_TIMEOUT"
                )
        );

        when(notification.isExpired(any(Instant.class)))
                .thenReturn(false, true);

        when(dispatch.markCancelled(
                notificationId,
                claimToken,
                "OTP_EXPIRED"
        )).thenReturn(true);

        worker.process();

        verify(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verify(dispatch).markCancelled(
                notificationId,
                claimToken,
                "OTP_EXPIRED"
        );

        verifyNoRetry();

        verifyNotMarkedAsSent();

        verifyNotMarkedAsFailed();
    }

    // CT23

    @Test
    void shouldNotClassifyPersistenceFailureAsDecryptionFailure() {

        prepareClaim();

        preparePayload("invalid-code\n" + EMAIL);

        var persistenceFailure =
                new IllegalStateException(
                        "Persistence unavailable"
                );

        when(dispatch.markFailed(
                notificationId,
                claimToken,
                "INVALID_PAYLOAD"
        )).thenThrow(persistenceFailure);

        assertThatThrownBy(worker::process)
                .isSameAs(persistenceFailure);

        verify(dispatch).markFailed(
                notificationId,
                claimToken,
                "INVALID_PAYLOAD"
        );

        verify(dispatch, never()).markFailed(
                notificationId,
                claimToken,
                "DECRYPTION_FAILED"
        );

        verifyNoInteractions(
                notifications,
                eligibility
        );
    }

    // CT24

    @Test
    void shouldNotScheduleImmediateRetryWhenMarkSentFails() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        var persistenceFailure =
                new IllegalStateException(
                        "Persistence unavailable"
                );

        when(dispatch.markSent(
                notificationId,
                claimToken
        )).thenThrow(persistenceFailure);

        assertThatThrownBy(worker::process)
                .isSameAs(persistenceFailure);

        verify(notifications).send(
                VerificationChannel.EMAIL,
                EMAIL,
                CODE
        );

        verify(dispatch).markSent(
                notificationId,
                claimToken
        );

        verify(dispatch, never()).scheduleRetry(
                any(UUID.class),
                any(UUID.class),
                any(Instant.class),
                anyString()
        );

        verify(dispatch, never()).markFailed(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).markCancelled(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );
    }

    // CT25

    @Test
    void shouldNotSendWhenEligibilityCheckFails() {

        prepareEligibleNotification(
                VerificationChannel.EMAIL,
                EMAIL,
                true
        );

        String hash = otpCrypto.hashCode(
                tenantId,
                verificationId,
                VerificationChannel.EMAIL.name(),
                CODE
        );

        var persistenceFailure =
                new IllegalStateException(
                        "Persistence unavailable"
                );

        when(eligibility.isEligible(
                notificationId,
                tenantId,
                verificationId,
                claimToken,
                VerificationChannel.EMAIL,
                hash,
                EMAIL
        )).thenThrow(persistenceFailure);

        assertThatThrownBy(worker::process)
                .isSameAs(persistenceFailure);

        verifyNoInteractions(notifications);

        verify(dispatch, never()).markSent(
                any(UUID.class),
                any(UUID.class)
        );

        verify(dispatch, never()).markFailed(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).markCancelled(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );

        verify(dispatch, never()).scheduleRetry(
                any(UUID.class),
                any(UUID.class),
                any(Instant.class),
                anyString()
        );
    }

    private void prepareProviderFailure(
            VerificationChannel channel,
            String destination,
            NotificationProviderException failure
    ) {

        prepareEligibleNotification(
                channel,
                destination,
                true
        );

        doThrow(failure)
                .when(notifications)
                .send(
                        channel,
                        destination,
                        CODE
                );
    }

    private void prepareRetry(
            int attempts,
            Duration remainingLifetime
    ) {

        when(notification.hasRemainingAttempts())
                .thenReturn(true);

        when(notification.attempts())
                .thenReturn(attempts);

        when(notification.expiresAt())
                .thenReturn(
                        Instant.now().plus(remainingLifetime)
                );
    }

    private void verifyScheduledRetry(
            Instant before,
            Instant after,
            Duration expectedDelay,
            String errorCode
    ) {

        verify(dispatch).scheduleRetry(
                eq(notificationId),
                eq(claimToken),
                argThat((Instant nextAttempt) ->
                        nextAttempt != null
                                && !nextAttempt.isBefore(
                                before.plus(expectedDelay)
                        )
                                && !nextAttempt.isAfter(
                                after.plus(expectedDelay)
                        )
                ),
                eq(errorCode)
        );
    }

    private void verifyNoRetry() {

        verify(dispatch, never()).scheduleRetry(
                any(UUID.class),
                any(UUID.class),
                any(Instant.class),
                anyString()
        );
    }

    private void verifyNotMarkedAsSent() {

        verify(dispatch, never()).markSent(
                any(UUID.class),
                any(UUID.class)
        );
    }

    private void verifyNotMarkedAsFailed() {

        verify(dispatch, never()).markFailed(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );
    }

    private void verifyNotCancelled() {

        verify(dispatch, never()).markCancelled(
                any(UUID.class),
                any(UUID.class),
                anyString()
        );
    }
}
