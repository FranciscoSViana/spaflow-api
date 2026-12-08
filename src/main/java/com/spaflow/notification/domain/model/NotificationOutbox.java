package com.spaflow.notification.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationOutbox(

        UUID id,
        UUID tenantId,

        NotificationEventType eventType,
        NotificationChannel channel,

        NotificationReference reference,

        UUID templateId,

        String idempotencyKey,

        EncryptedNotificationPayload payload,

        NotificationStatus status,

        int attempts,
        int maxAttempts,

        Instant scheduledAt,
        Instant nextAttemptAt,
        Instant expiresAt,

        UUID claimToken,
        Instant lockedUntil,

        Instant sentAt,
        Instant finishedAt,

        String lastErrorCode,

        Instant createdAt,
        Instant updatedAt

) {

    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    public static final int MAX_ALLOWED_ATTEMPTS = 20;

    public static final Duration MIN_LEASE =
            Duration.ofSeconds(5);

    public static final Duration MAX_LEASE =
            Duration.ofMinutes(10);

    public NotificationOutbox {

        Objects.requireNonNull(id);

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(eventType);

        Objects.requireNonNull(channel);

        Objects.requireNonNull(reference);

        Objects.requireNonNull(templateId);

        Objects.requireNonNull(payload);

        Objects.requireNonNull(status);

        Objects.requireNonNull(scheduledAt);

        Objects.requireNonNull(nextAttemptAt);

        Objects.requireNonNull(expiresAt);

        reference.validateFor(eventType);

        NotificationValidation.requiredText(
                idempotencyKey,
                128,
                "notification idempotency key"
        );

        NotificationValidation.requireChronology(
                createdAt,
                updatedAt
        );

        NotificationValidation.require(
                !scheduledAt.isBefore(createdAt)
                        && !nextAttemptAt.isBefore(scheduledAt)
                        && expiresAt.isAfter(scheduledAt),
                "Invalid notification scheduling"
        );

        NotificationValidation.require(
                maxAttempts >= 1
                        && maxAttempts <= MAX_ALLOWED_ATTEMPTS
                        && attempts >= 0
                        && attempts <= maxAttempts,
                "Invalid notification attempts"
        );

        if (status.isDispatchable()) {

            NotificationValidation.require(
                    attempts < maxAttempts,
                    "Notification has exhausted its attempts"
            );

            NotificationValidation.require(
                    nextAttemptAt.isBefore(expiresAt),
                    "Notification retry exceeds expiration"
            );
        }

        if (status == NotificationStatus.PENDING) {

            NotificationValidation.require(
                    attempts == 0,
                    "Pending notification cannot have attempts"
            );
        }

        if (status == NotificationStatus.PROCESSING
                || status == NotificationStatus.RETRY
                || status == NotificationStatus.SENT) {

            NotificationValidation.require(
                    attempts > 0,
                    "Notification requires a processing attempt"
            );
        }

        if (status.isProcessing()) {

            NotificationValidation.require(
                    claimToken != null && lockedUntil != null,
                    "Processing notification requires a claim"
            );

        } else {

            NotificationValidation.require(
                    claimToken == null && lockedUntil == null,
                    "Notification cannot retain a claim"
            );
        }

        NotificationValidation.require(
                status.isTerminal() == (finishedAt != null),
                "Invalid notification completion"
        );

        if (finishedAt != null) {

            NotificationValidation.require(
                    !finishedAt.isBefore(createdAt),
                    "Invalid notification completion date"
            );
        }

        if (status == NotificationStatus.SENT) {

            NotificationValidation.require(
                    sentAt != null && sentAt.equals(finishedAt),
                    "Sent notification requires a sent date"
            );

        } else {

            NotificationValidation.require(
                    sentAt == null,
                    "Notification cannot have a sent date"
            );
        }

        if (lastErrorCode != null) {

            NotificationValidation.errorCode(lastErrorCode);
        }

        if (status == NotificationStatus.RETRY
                || status == NotificationStatus.FAILED
                || status == NotificationStatus.CANCELLED) {

            NotificationValidation.errorCode(lastErrorCode);
        }

        if (status == NotificationStatus.PENDING
                || status == NotificationStatus.SENT) {

            NotificationValidation.require(
                    lastErrorCode == null,
                    "Notification cannot retain an error code"
            );
        }
    }

    public static NotificationOutbox create(
            UUID id,
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationReference reference,
            UUID templateId,
            String idempotencyKey,
            EncryptedNotificationPayload payload,
            int maxAttempts,
            Instant scheduledAt,
            Instant expiresAt,
            Instant now
    ) {

        return new NotificationOutbox(
                id,
                tenantId,
                eventType,
                channel,
                reference,
                templateId,
                idempotencyKey,
                payload,
                NotificationStatus.PENDING,
                0,
                maxAttempts,
                scheduledAt,
                scheduledAt,
                expiresAt,
                null,
                null,
                null,
                null,
                null,
                now,
                now
        );
    }

    public boolean isExpired(Instant now) {

        Objects.requireNonNull(now);

        return !expiresAt.isAfter(now);
    }

    public boolean hasRemainingAttempts() {

        return attempts < maxAttempts;
    }

    public boolean canBeClaimed(Instant now) {

        Objects.requireNonNull(now);

        return status.isDispatchable()
                && hasRemainingAttempts()
                && !isExpired(now)
                && !nextAttemptAt.isAfter(now)
                && !updatedAt.isAfter(now);
    }

    public boolean hasActiveClaim(
            UUID token,
            Instant now
    ) {

        Objects.requireNonNull(now);

        return status.isProcessing()
                && token != null
                && token.equals(claimToken)
                && lockedUntil.isAfter(now)
                && !updatedAt.isAfter(now);
    }

    public NotificationOutbox claim(
            UUID token,
            Duration leaseDuration,
            Instant now
    ) {

        Objects.requireNonNull(token);

        Objects.requireNonNull(leaseDuration);

        NotificationValidation.require(
                leaseDuration.compareTo(MIN_LEASE) >= 0
                        && leaseDuration.compareTo(MAX_LEASE) <= 0,
                "Invalid notification lease duration"
        );

        NotificationValidation.require(
                canBeClaimed(now),
                "Notification cannot be claimed"
        );

        return transition(
                NotificationStatus.PROCESSING,
                attempts + 1,
                nextAttemptAt,
                token,
                now.plus(leaseDuration),
                null,
                null,
                lastErrorCode,
                now
        );
    }

    public NotificationOutbox markSent(
            UUID token,
            Instant now
    ) {

        requireActiveClaim(token, now);

        return transition(
                NotificationStatus.SENT,
                attempts,
                nextAttemptAt,
                null,
                null,
                now,
                now,
                null,
                now
        );
    }

    public NotificationOutbox scheduleRetry(
            UUID token,
            Instant retryAt,
            String errorCode,
            Instant now
    ) {

        requireActiveClaim(token, now);

        Objects.requireNonNull(retryAt);

        NotificationValidation.errorCode(errorCode);

        NotificationValidation.require(
                retryAt.isAfter(now),
                "Retry must be scheduled in the future"
        );

        return retryOrFail(
                retryAt,
                errorCode,
                now
        );
    }

    public NotificationOutbox markFailed(
            UUID token,
            String errorCode,
            Instant now
    ) {

        requireActiveClaim(token, now);

        return finish(
                NotificationStatus.FAILED,
                errorCode,
                now
        );
    }

    public NotificationOutbox cancelClaimed(
            UUID token,
            String reason,
            Instant now
    ) {

        requireActiveClaim(token, now);

        return finish(
                NotificationStatus.CANCELLED,
                reason,
                now
        );
    }

    public NotificationOutbox cancelPending(
            String reason,
            Instant now
    ) {

        NotificationValidation.require(
                status.isDispatchable(),
                "Notification cannot be cancelled"
        );

        return finish(
                NotificationStatus.CANCELLED,
                reason,
                now
        );
    }

    public NotificationOutbox recoverExpiredClaim(
            Instant retryAt,
            Instant now
    ) {

        Objects.requireNonNull(retryAt);

        Objects.requireNonNull(now);

        NotificationValidation.require(
                status.isProcessing()
                        && !lockedUntil.isAfter(now),
                "Notification claim has not expired"
        );

        NotificationValidation.require(
                retryAt.isAfter(now),
                "Recovery retry must be in the future"
        );

        return retryOrFail(
                retryAt,
                "LEASE_EXPIRED",
                now
        );
    }

    public NotificationOutbox cancelExpired(
            Instant now
    ) {

        NotificationValidation.require(
                status.isDispatchable() && isExpired(now),
                "Notification cannot be expired"
        );

        return finish(
                NotificationStatus.CANCELLED,
                "NOTIFICATION_EXPIRED",
                now
        );
    }

    private NotificationOutbox retryOrFail(
            Instant retryAt,
            String errorCode,
            Instant now
    ) {

        if (isExpired(now)) {

            return finish(
                    NotificationStatus.FAILED,
                    "NOTIFICATION_EXPIRED",
                    now
            );
        }

        if (!hasRemainingAttempts()) {

            return finish(
                    NotificationStatus.FAILED,
                    errorCode,
                    now
            );
        }

        if (!retryAt.isBefore(expiresAt)) {

            return finish(
                    NotificationStatus.FAILED,
                    "RETRY_WINDOW_EXHAUSTED",
                    now
            );
        }

        return transition(
                NotificationStatus.RETRY,
                attempts,
                retryAt,
                null,
                null,
                null,
                null,
                errorCode,
                now
        );
    }

    private NotificationOutbox finish(
            NotificationStatus target,
            String errorCode,
            Instant now
    ) {

        NotificationValidation.errorCode(errorCode);

        return transition(
                target,
                attempts,
                nextAttemptAt,
                null,
                null,
                null,
                now,
                errorCode,
                now
        );
    }

    private void requireActiveClaim(
            UUID token,
            Instant now
    ) {

        NotificationValidation.require(
                hasActiveClaim(token, now),
                "Notification claim is no longer valid"
        );
    }

    private NotificationOutbox transition(
            NotificationStatus target,
            int attempts,
            Instant nextAttemptAt,
            UUID claimToken,
            Instant lockedUntil,
            Instant sentAt,
            Instant finishedAt,
            String errorCode,
            Instant now
    ) {

        NotificationValidation.requireChronology(
                updatedAt,
                now
        );

        return new NotificationOutbox(
                id,
                tenantId,
                eventType,
                channel,
                reference,
                templateId,
                idempotencyKey,
                payload,
                target,
                attempts,
                maxAttempts,
                scheduledAt,
                nextAttemptAt,
                expiresAt,
                claimToken,
                lockedUntil,
                sentAt,
                finishedAt,
                errorCode,
                createdAt,
                now
        );
    }

    @Override
    public String toString() {

        return "NotificationOutbox["
                + "id=" + id
                + ", eventType=" + eventType
                + ", channel=" + channel
                + ", status=" + status
                + ", attempts=" + attempts
                + ", maxAttempts=" + maxAttempts
                + "]";
    }
}
