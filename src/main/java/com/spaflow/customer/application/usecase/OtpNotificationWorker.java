package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.NotificationProviderException;
import com.spaflow.customer.application.port.out.OtpNotificationDispatchPort;
import com.spaflow.customer.application.port.out.OtpNotificationEligibilityPort;
import com.spaflow.customer.application.port.out.OtpNotificationPort;
import com.spaflow.customer.domain.model.OtpNotification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@ConditionalOnProperty(
        prefix = "spaflow.public-booking.verification.outbox",
        name = "enabled",
        havingValue = "true"
)
public class OtpNotificationWorker {

    private static final Logger log =
            LoggerFactory.getLogger(
                    OtpNotificationWorker.class
            );

    private final OtpNotificationDispatchPort dispatch;
    private final OtpNotificationEligibilityPort eligibility;
    private final OtpNotificationPort notifications;
    private final OtpPayloadCryptoService payloadCrypto;
    private final OtpCryptoService otpCrypto;
    private final OtpNotificationBackoffPolicy backoff;

    private final Duration leaseDuration;

    public OtpNotificationWorker(
            OtpNotificationDispatchPort dispatch,
            OtpNotificationEligibilityPort eligibility,
            OtpNotificationPort notifications,
            OtpPayloadCryptoService payloadCrypto,
            OtpCryptoService otpCrypto,
            OtpNotificationBackoffPolicy backoff,

            @Value("${spaflow.public-booking.verification.outbox.lease-duration:PT30S}")
            Duration leaseDuration
    ) {

        if (leaseDuration.compareTo(Duration.ofSeconds(5)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(10)) > 0) {

            throw new IllegalArgumentException(
                    "Lease do outbox inválido"
            );
        }

        this.dispatch = dispatch;
        this.eligibility = eligibility;
        this.notifications = notifications;
        this.payloadCrypto = payloadCrypto;
        this.otpCrypto = otpCrypto;
        this.backoff = backoff;
        this.leaseDuration = leaseDuration;
    }

    public void process() {

        dispatch.recoverExpiredClaims();

        dispatch.cancelExpiredNotifications();

        List<OtpNotification> claimed =
                dispatch.claim(1, leaseDuration);

        for (OtpNotification notification : claimed) {
            processNotification(notification);
        }
    }

    private void processNotification(
            OtpNotification notification
    ) {

        if (notification.isExpired(Instant.now())) {

            cancel(notification, "OTP_EXPIRED");
            return;
        }

        if (!payloadCrypto.keyVersion().equals(
                notification.encryptionKeyVersion()
        )) {

            fail(notification, "UNSUPPORTED_KEY_VERSION");
            return;
        }

        String plaintext;

        try {

            plaintext = payloadCrypto.decrypt(
                    notification.tenantId(),
                    notification.id(),
                    notification.encryptedPayload()
            );

        } catch (IllegalStateException exception) {

            fail(notification, "DECRYPTION_FAILED");
            return;
        }

        String[] parts = plaintext.split("\n", -1);

        if (parts.length != 2
                || !parts[0].matches("[0-9]{6}")
                || parts[1].isBlank()
                || parts[1].contains("\r")) {

            fail(notification, "INVALID_PAYLOAD");
            return;
        }

        String code = parts[0];
        String destination = parts[1];

        String codeHash = otpCrypto.hashCode(
                notification.tenantId(),
                notification.verificationId(),
                notification.channel().name(),
                code
        );

        boolean eligible = eligibility.isEligible(
                notification.id(),
                notification.tenantId(),
                notification.verificationId(),
                notification.claimToken(),
                notification.channel(),
                codeHash,
                destination
        );

        if (!eligible) {

            cancel(notification, "OTP_NOT_ELIGIBLE");
            return;
        }

        try {

            notifications.send(

                    notification.channel(),

                    destination,

                    code
            );

        } catch (NotificationProviderException exception) {

            handleProviderFailure(
                    notification,
                    exception
            );

            return;

        } catch (RuntimeException exception) {

            retry(

                    notification,

                    "PROVIDER_ERROR",

                    Duration.ZERO
            );

            return;
        }

        boolean updated = dispatch.markSent(
                notification.id(),
                notification.claimToken()
        );

        if (!updated) {

            log.warn(
                    "OTP enviado, mas claim não está mais vigente. notificationId={}",
                    notification.id()
            );

            return;
        }

        log.debug(
                "Notificação OTP processada. notificationId={}",
                notification.id()
        );
    }

    private void handleProviderFailure(

            OtpNotification notification,

            NotificationProviderException exception
    ) {

        if (notification.isExpired(Instant.now())) {

            cancel(
                    notification,
                    "OTP_EXPIRED"
            );

            return;
        }

        if (!exception.isRetryable()) {

            fail(

                    notification,

                    exception.errorCode()
            );

            return;
        }

        retry(

                notification,

                exception.errorCode(),

                exception.retryAfter()
                        .orElse(Duration.ZERO)
        );
    }

    private void retry(

            OtpNotification notification,

            String errorCode,

            Duration providerDelay
    ) {

        Instant now = Instant.now();

        if (notification.isExpired(now)) {

            cancel(

                    notification,

                    "OTP_EXPIRED"
            );

            return;
        }

        if (!notification.hasRemainingAttempts()) {

            fail(

                    notification,

                    errorCode
            );

            return;
        }

        Duration backoffDelay = backoff.calculate(
                notification.attempts()
        );

        Duration effectiveDelay =

                backoffDelay.compareTo(providerDelay) >= 0

                        ? backoffDelay

                        : providerDelay;

        Duration remainingLifetime = Duration.between(

                now,

                notification.expiresAt()
        );

        if (effectiveDelay.compareTo(remainingLifetime) >= 0) {

            cancel(

                    notification,

                    "OTP_RETRY_EXCEEDS_EXPIRATION"
            );

            return;
        }

        Instant nextAttemptAt =
                now.plus(effectiveDelay);

        boolean updated = dispatch.scheduleRetry(

                notification.id(),

                notification.claimToken(),

                nextAttemptAt,

                errorCode
        );

        if (!updated) {

            log.warn(

                    "OTP retry rejected. notificationId={}, errorCode={}",

                    notification.id(),

                    errorCode
            );
        }
    }

    private void fail(
            OtpNotification notification,
            String errorCode
    ) {

        boolean updated = dispatch.markFailed(
                notification.id(),
                notification.claimToken(),
                errorCode
        );

        log.warn(
                "Falha OTP. notificationId={}, errorCode={}, updated={}",
                notification.id(),
                errorCode,
                updated
        );
    }

    private void cancel(
            OtpNotification notification,
            String reason
    ) {

        boolean updated = dispatch.markCancelled(
                notification.id(),
                notification.claimToken(),
                reason
        );

        log.debug(
                "Cancelamento OTP. notificationId={}, reason={}, updated={}",
                notification.id(),
                reason,
                updated
        );
    }
}
