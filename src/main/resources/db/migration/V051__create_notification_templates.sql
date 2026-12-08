CREATE TABLE notification_templates
(
    id               UUID PRIMARY KEY,
    tenant_id        UUID        NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    event_type       VARCHAR(40) NOT NULL,
    channel          VARCHAR(10) NOT NULL,

    template_version INTEGER     NOT NULL,
    subject          VARCHAR(200),
    body             TEXT        NOT NULL,

    active           BOOLEAN     NOT NULL DEFAULT FALSE,

    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ux_notification_templates_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ux_notification_templates_reference
        UNIQUE (tenant_id, id, event_type, channel),

    CONSTRAINT ux_notification_templates_version
        UNIQUE (
                tenant_id,
                event_type,
                channel,
                template_version
            ),

    CONSTRAINT ck_notification_templates_event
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

    CONSTRAINT ck_notification_templates_channel
        CHECK (channel IN ('EMAIL', 'SMS')),

    CONSTRAINT ck_notification_templates_version
        CHECK (template_version >= 1),

    CONSTRAINT ck_notification_templates_subject
        CHECK (
            (
                channel = 'EMAIL'
                    AND subject IS NOT NULL
                    AND length(btrim(subject)) > 0
                    AND position(chr(13) IN subject) = 0
                    AND position(chr(10) IN subject) = 0
                )
                OR
            (
                channel = 'SMS'
                    AND subject IS NULL
                )
            ),

    CONSTRAINT ck_notification_templates_body
        CHECK (
            length(btrim(body)) > 0
                AND length(body) <= 10000
            ),

    CONSTRAINT ck_notification_templates_dates
        CHECK (updated_at >= created_at)
);

CREATE UNIQUE INDEX ux_notification_templates_active
    ON notification_templates (
                               tenant_id,
                               event_type,
                               channel
        ) WHERE active = TRUE;

CREATE INDEX ix_notification_templates_history
    ON notification_templates (
                               tenant_id,
                               event_type,
                               channel,
                               template_version DESC
        );
