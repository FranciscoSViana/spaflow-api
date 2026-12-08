package com.spaflow.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationAttempt(

        UUID id,

        UUID tenantId,

        UUID notificationId,

        int attemptNumber,

        UUID claimToken,

        NotificationAttemptOutcome outcome,

        String errorCode,

        Instant startedAt,

        Instant finishedAt

) {

    public NotificationAttempt {

        Objects.requireNonNull(id);

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(notificationId);

        Objects.requireNonNull(claimToken);

        Objects.requireNonNull(outcome);

        NotificationValidation.require(
                attemptNumber >= 1
                        && attemptNumber <= 20,
                "Invalid notification attempt number"
        );

        NotificationValidation.requireChronology(
                startedAt,
                finishedAt
        );

        if (outcome.isSuccessful()) {

            NotificationValidation.require(
                    errorCode == null,
                    "Successful attempt cannot have an error"
            );

        } else {

            NotificationValidation.errorCode(errorCode);
        }
    }

    public static NotificationAttempt create(
            NotificationOutbox claimedNotification,
            NotificationAttemptOutcome outcome,
            String errorCode,
            Instant finishedAt
    ) {

        Objects.requireNonNull(claimedNotification);

        NotificationValidation.require(
                claimedNotification.status().isProcessing(),
                "Attempt requires a claimed notification"
        );

        return new NotificationAttempt(
                UUID.randomUUID(),
                claimedNotification.tenantId(),
                claimedNotification.id(),
                claimedNotification.attempts(),
                claimedNotification.claimToken(),
                outcome,
                errorCode,
                claimedNotification.updatedAt(),
                finishedAt
        );
    }
}
