package com.spaflow.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationSummary(

        UUID id,

        UUID tenantId,

        NotificationEventType eventType,

        NotificationChannel channel,

        NotificationReference reference,

        UUID templateId,

        NotificationStatus status,

        int attempts,

        int maxAttempts,

        Instant scheduledAt,

        Instant nextAttemptAt,

        Instant expiresAt,

        Instant sentAt,

        Instant finishedAt,

        String lastErrorCode,

        Instant createdAt,

        Instant updatedAt

) {

    public static NotificationSummary from(
            NotificationOutbox notification
    ) {

        Objects.requireNonNull(notification);

        return new NotificationSummary(
                notification.id(),
                notification.tenantId(),
                notification.eventType(),
                notification.channel(),
                notification.reference(),
                notification.templateId(),
                notification.status(),
                notification.attempts(),
                notification.maxAttempts(),
                notification.scheduledAt(),
                notification.nextAttemptAt(),
                notification.expiresAt(),
                notification.sentAt(),
                notification.finishedAt(),
                notification.lastErrorCode(),
                notification.createdAt(),
                notification.updatedAt()
        );
    }
}
