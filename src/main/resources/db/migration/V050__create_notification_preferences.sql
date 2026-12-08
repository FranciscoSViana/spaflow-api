CREATE TABLE notification_preferences
(
    id                      UUID PRIMARY KEY,
    tenant_id               UUID        NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    event_type              VARCHAR(40) NOT NULL,
    channel                 VARCHAR(10) NOT NULL,
    enabled                 BOOLEAN     NOT NULL DEFAULT FALSE,
    reminder_offset_minutes INTEGER,

    version                 BIGINT      NOT NULL DEFAULT 0,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ux_notification_preferences_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ux_notification_preferences_event_channel
        UNIQUE (tenant_id, event_type, channel),

    CONSTRAINT ck_notification_preferences_event
        CHECK (
            event_type IN (
                           'BOOKING_REQUESTED',
                           'BOOKING_CONFIRMED',
                           'BOOKING_CANCELLED',
                           'BOOKING_RESCHEDULED',
                           'BOOKING_REMINDER',
                           'PAYMENT_RECEIVED',
                           'PAYMENT_REFUNDED'
                )
            ),

    CONSTRAINT ck_notification_preferences_channel
        CHECK (channel IN ('EMAIL', 'SMS')),

    CONSTRAINT ck_notification_preferences_reminder
        CHECK (
            (
                event_type = 'BOOKING_REMINDER'
                    AND reminder_offset_minutes IS NOT NULL
                    AND reminder_offset_minutes BETWEEN 15 AND 10080
                )
                OR
            (
                event_type <> 'BOOKING_REMINDER'
                    AND reminder_offset_minutes IS NULL
                )
            ),

    CONSTRAINT ck_notification_preferences_version
        CHECK (version >= 0),

    CONSTRAINT ck_notification_preferences_dates
        CHECK (updated_at >= created_at)
);

CREATE INDEX ix_notification_preferences_enabled
    ON notification_preferences (
                                 tenant_id,
                                 event_type,
                                 channel
        ) WHERE enabled = TRUE;
