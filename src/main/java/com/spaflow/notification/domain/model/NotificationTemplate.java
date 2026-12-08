package com.spaflow.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationTemplate(

        UUID id,
        UUID tenantId,

        NotificationEventType eventType,
        NotificationChannel channel,

        int templateVersion,

        String subject,
        String body,

        boolean active,

        Instant createdAt,
        Instant updatedAt

) {

    public static final int MAX_SUBJECT_LENGTH = 200;

    public static final int MAX_BODY_LENGTH = 10000;

    public NotificationTemplate {

        Objects.requireNonNull(id);

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(eventType);

        Objects.requireNonNull(channel);

        NotificationValidation.require(
                templateVersion >= 1,
                "Invalid template version"
        );

        if (channel.requiresSubject()) {

            NotificationValidation.requiredText(
                    subject,
                    MAX_SUBJECT_LENGTH,
                    "template subject"
            );

            NotificationValidation.require(
                    !subject.contains("\r")
                            && !subject.contains("\n"),
                    "Invalid template subject"
            );

        } else {

            NotificationValidation.require(
                    subject == null,
                    "Subject is not allowed for this channel"
            );
        }

        NotificationValidation.requiredText(
                body,
                MAX_BODY_LENGTH,
                "template body"
        );

        NotificationValidation.requireChronology(
                createdAt,
                updatedAt
        );
    }

    public static NotificationTemplate create(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            int templateVersion,
            String subject,
            String body,
            Instant now
    ) {

        return new NotificationTemplate(
                UUID.randomUUID(),
                tenantId,
                eventType,
                channel,
                templateVersion,
                subject,
                body,
                false,
                now,
                now
        );
    }

    public NotificationTemplate nextVersion(
            String subject,
            String body,
            Instant now
    ) {

        NotificationValidation.requireChronology(
                updatedAt,
                now
        );

        return create(
                tenantId,
                eventType,
                channel,
                Math.incrementExact(templateVersion),
                subject,
                body,
                now
        );
    }

    public NotificationTemplate activate(Instant now) {

        return changeStatus(true, now);
    }

    public NotificationTemplate deactivate(Instant now) {

        return changeStatus(false, now);
    }

    private NotificationTemplate changeStatus(
            boolean active,
            Instant now
    ) {

        NotificationValidation.requireChronology(
                updatedAt,
                now
        );

        if (this.active == active) {

            return this;
        }

        return new NotificationTemplate(
                id,
                tenantId,
                eventType,
                channel,
                templateVersion,
                subject,
                body,
                active,
                createdAt,
                now
        );
    }

    @Override
    public String toString() {

        return "NotificationTemplate["
                + "id=" + id
                + ", eventType=" + eventType
                + ", channel=" + channel
                + ", templateVersion=" + templateVersion
                + ", active=" + active
                + "]";
    }
}
