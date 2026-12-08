package com.spaflow.notification.application.service;

import com.spaflow.notification.application.config.NotificationWorkerProperties;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.domain.model.NotificationAttempt;
import com.spaflow.notification.domain.model.NotificationAttemptOutcome;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.service.NotificationBackoffPolicy;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
@ConditionalOnProperty(
        prefix = "spaflow.notification.worker",
        name = "enabled",
        havingValue = "true"
)
public class NotificationWorker {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(NotificationWorker.class);

    private final NotificationDispatchPort dispatch;
    private final NotificationEligibilityPort eligibility;
    private final NotificationPayloadCryptoPort crypto;
    private final NotificationDeliveryPort delivery;
    private final DatabaseTimePort databaseTime;
    private final NotificationWorkerProperties properties;

    private final NotificationBackoffPolicy backoff =
            NotificationBackoffPolicy.defaults();

    public NotificationWorker(
            NotificationDispatchPort dispatch,
            NotificationEligibilityPort eligibility,
            NotificationPayloadCryptoPort crypto,
            NotificationDeliveryPort delivery,
            DatabaseTimePort databaseTime,
            NotificationWorkerProperties properties
    ) {

        this.dispatch = Objects.requireNonNull(dispatch);
        this.eligibility = Objects.requireNonNull(eligibility);
        this.crypto = Objects.requireNonNull(crypto);
        this.delivery = Objects.requireNonNull(delivery);
        this.databaseTime = Objects.requireNonNull(databaseTime);
        this.properties = Objects.requireNonNull(properties);
    }

    @Transactional(propagation = Propagation.NEVER)
    public void runCycle() {

        if (!properties.enabled()) {
            return;
        }

        recoverExpiredClaims();

        dispatch.cancelExpiredNotifications(
                properties.batchSize()
        );

        for (int index = 0;
             index < properties.batchSize();
             index++) {

            List<NotificationOutbox> claimed =
                    dispatch.claim(
                            1,
                            properties.leaseDuration()
                    );

            if (claimed.isEmpty()) {
                break;
            }

            NotificationOutbox notification =
                    claimed.getFirst();

            try {

                process(notification);

            } catch (RuntimeException exception) {

                LOGGER.error(
                        "Notification processing interrupted. "
                                + "notificationId={}, errorType={}",
                        notification.id(),
                        exception.getClass().getSimpleName()
                );
            }
        }
    }

    private void process(NotificationOutbox notification) {

        Instant now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        if (notification.isExpired(now)) {

            cancel(
                    notification,
                    "NOTIFICATION_EXPIRED"
            );

            return;
        }

        if (!eligibility.isEligible(notification, now)) {

            cancel(
                    notification,
                    "NOTIFICATION_NOT_ELIGIBLE"
            );

            return;
        }

        NotificationMessage message;

        try {

            message = crypto.decrypt(
                    notification.tenantId(),
                    notification.id(),
                    notification.payload()
            );

        } catch (RuntimeException exception) {

            retry(
                    notification,
                    "PAYLOAD_DECRYPTION_FAILED",
                    null
            );

            return;
        }

        if (message == null
                || message.channel() != notification.channel()) {

            fail(
                    notification,
                    "PAYLOAD_CHANNEL_MISMATCH"
            );

            return;
        }

        now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        if (notification.isExpired(now)) {

            cancel(
                    notification,
                    "NOTIFICATION_EXPIRED"
            );

            return;
        }

        if (!eligibility.isEligible(
                notification,
                message,
                now
        )) {

            cancel(
                    notification,
                    "NOTIFICATION_NOT_ELIGIBLE"
            );

            return;
        }

        now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        if (notification.isExpired(now)) {

            cancel(
                    notification,
                    "NOTIFICATION_EXPIRED"
            );

            return;
        }

        try {

            delivery.send(
                    notification.tenantId(),
                    notification.id(),
                    message
            );

        } catch (NotificationDeliveryException exception) {

            if (exception.isRetryable()) {

                retry(
                        notification,
                        exception.errorCode(),
                        exception.retryAfter().orElse(null)
                );

            } else {

                fail(
                        notification,
                        exception.errorCode()
                );
            }

            return;

        } catch (RuntimeException exception) {

            retry(
                    notification,
                    "UNEXPECTED_DELIVERY_FAILURE",
                    null
            );

            return;
        }

        markSent(notification);
    }

    private void markSent(
            NotificationOutbox notification
    ) {

        Instant now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        NotificationOutbox completed =
                notification.markSent(
                        notification.claimToken(),
                        now
                );

        complete(
                notification,
                completed,
                NotificationAttemptOutcome.SENT,
                null,
                now
        );
    }

    private void fail(
            NotificationOutbox notification,
            String errorCode
    ) {

        Instant now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        NotificationOutbox completed =
                notification.markFailed(
                        notification.claimToken(),
                        errorCode,
                        now
                );

        complete(
                notification,
                completed,
                NotificationAttemptOutcome.PERMANENT_FAILURE,
                errorCode,
                now
        );
    }

    private void cancel(
            NotificationOutbox notification,
            String reason
    ) {

        Instant now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        NotificationOutbox completed =
                notification.cancelClaimed(
                        notification.claimToken(),
                        reason,
                        now
                );

        complete(
                notification,
                completed,
                NotificationAttemptOutcome.CANCELLED,
                reason,
                now
        );
    }

    private void retry(
            NotificationOutbox notification,
            String errorCode,
            Duration providerRetryAfter
    ) {

        Instant now = databaseTime.now();

        if (!hasActiveClaim(notification, now)) {
            return;
        }

        Duration delay = backoff.calculate(
                notification.attempts(),
                providerRetryAfter
        );

        Instant retryAt = calculateRetryAt(
                notification,
                now,
                delay
        );

        NotificationOutbox completed =
                notification.scheduleRetry(
                        notification.claimToken(),
                        retryAt,
                        errorCode,
                        now
                );

        complete(
                notification,
                completed,
                NotificationAttemptOutcome.RETRYABLE_FAILURE,
                errorCode,
                now
        );
    }

    private void recoverExpiredClaims() {

        List<NotificationOutbox> expired =
                dispatch.findExpiredClaims(
                        properties.batchSize()
                );

        for (NotificationOutbox notification : expired) {

            try {

                recover(notification);

            } catch (RuntimeException exception) {

                LOGGER.error(
                        "Notification claim recovery interrupted. "
                                + "notificationId={}, errorType={}",
                        notification.id(),
                        exception.getClass().getSimpleName()
                );
            }
        }
    }

    private void recover(
            NotificationOutbox notification
    ) {

        Instant now = databaseTime.now();

        if (!notification.status().isProcessing()
                || notification.lockedUntil().isAfter(now)) {

            return;
        }

        Duration delay =
                backoff.calculate(notification.attempts());

        Instant retryAt = calculateRetryAt(
                notification,
                now,
                delay
        );

        NotificationOutbox recovered =
                notification.recoverExpiredClaim(
                        retryAt,
                        now
                );

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        notification,
                        NotificationAttemptOutcome.LEASE_EXPIRED,
                        "LEASE_EXPIRED",
                        now
                );

        boolean updated =
                dispatch.recoverExpiredClaim(
                        notification,
                        recovered,
                        attempt
                );

        if (updated) {

            LOGGER.info(
                    "Notification claim recovered. "
                            + "notificationId={}, status={}",
                    notification.id(),
                    recovered.status()
            );
        }
    }

    private Instant calculateRetryAt(
            NotificationOutbox notification,
            Instant now,
            Duration delay
    ) {

        if (!notification.expiresAt().isAfter(now)) {

            return now.plusSeconds(1);
        }

        Duration remaining = Duration.between(
                now,
                notification.expiresAt()
        );

        if (delay.compareTo(remaining) >= 0) {

            return notification.expiresAt();
        }

        return now.plus(delay);
    }

    private boolean hasActiveClaim(
            NotificationOutbox notification,
            Instant now
    ) {

        boolean active =
                notification.hasActiveClaim(
                        notification.claimToken(),
                        now
                );

        if (!active) {

            LOGGER.warn(
                    "Notification claim no longer active. "
                            + "notificationId={}",
                    notification.id()
            );
        }

        return active;
    }

    private void complete(
            NotificationOutbox original,
            NotificationOutbox completed,
            NotificationAttemptOutcome outcome,
            String errorCode,
            Instant now
    ) {

        NotificationAttempt attempt =
                NotificationAttempt.create(
                        original,
                        outcome,
                        errorCode,
                        now
                );

        boolean updated =
                dispatch.completeAttempt(
                        original,
                        completed,
                        attempt
                );

        if (!updated) {

            LOGGER.warn(
                    "Notification completion rejected. "
                            + "notificationId={}",
                    original.id()
            );

            return;
        }

        LOGGER.info(
                "Notification processed. "
                        + "notificationId={}, status={}, attempt={}",
                completed.id(),
                completed.status(),
                completed.attempts()
        );
    }
}
