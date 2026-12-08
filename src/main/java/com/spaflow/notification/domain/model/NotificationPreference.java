package com.spaflow.notification.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record NotificationPreference(

        UUID id,
        UUID tenantId,

        NotificationEventType eventType,
        NotificationChannel channel,

        boolean enabled,
        Integer reminderOffsetMinutes,

        long version,

        Instant createdAt,
        Instant updatedAt

) {

    public static final int DEFAULT_REMINDER_MINUTES = 1440;

    public static final int MIN_REMINDER_MINUTES = 15;

    public static final int MAX_REMINDER_MINUTES = 10080;

    public NotificationPreference {

        Objects.requireNonNull(id, "id is required");

        Objects.requireNonNull(
                tenantId,
                "tenantId is required"
        );

        Objects.requireNonNull(
                eventType,
                "eventType is required"
        );

        Objects.requireNonNull(
                channel,
                "channel is required"
        );

        validateReminder(
                eventType,
                reminderOffsetMinutes
        );

        NotificationValidation.require(
                version >= 0,
                "Invalid preference version"
        );

        NotificationValidation.requireChronology(
                createdAt,
                updatedAt
        );
    }

    public static NotificationPreference create(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            boolean enabled,
            Integer reminderOffsetMinutes,
            Instant now
    ) {

        Objects.requireNonNull(eventType);

        Integer offset = reminderOffsetMinutes;

        if (eventType.isReminder() && offset == null) {

            offset = DEFAULT_REMINDER_MINUTES;
        }

        return new NotificationPreference(
                UUID.randomUUID(),
                tenantId,
                eventType,
                channel,
                enabled,
                offset,
                0,
                now,
                now
        );
    }

    public NotificationPreference update(
            boolean enabled,
            Integer reminderOffsetMinutes,
            Instant now
    ) {

        NotificationValidation.requireChronology(
                updatedAt,
                now
        );

        validateReminder(
                eventType,
                reminderOffsetMinutes
        );

        if (this.enabled == enabled
                && Objects.equals(
                this.reminderOffsetMinutes,
                reminderOffsetMinutes
        )) {

            return this;
        }

        return new NotificationPreference(
                id,
                tenantId,
                eventType,
                channel,
                enabled,
                reminderOffsetMinutes,
                Math.incrementExact(version),
                createdAt,
                now
        );
    }

    public NotificationPreference enable(Instant now) {

        return update(
                true,
                reminderOffsetMinutes,
                now
        );
    }

    public NotificationPreference disable(Instant now) {

        return update(
                false,
                reminderOffsetMinutes,
                now
        );
    }

    private static void validateReminder(
            NotificationEventType eventType,
            Integer offset
    ) {

        if (eventType.isReminder()) {

            NotificationValidation.require(
                    offset != null
                            && offset >= MIN_REMINDER_MINUTES
                            && offset <= MAX_REMINDER_MINUTES,
                    "Invalid reminder offset"
            );

            return;
        }

        NotificationValidation.require(
                offset == null,
                "Reminder offset is not allowed for this event"
        );
    }
}
