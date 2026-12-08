CREATE TABLE notification_reconciliation_history
(
    id                    UUID PRIMARY KEY,

    tenant_id             UUID         NOT NULL,

    notification_id       UUID         NOT NULL,

    previous_status       VARCHAR(20)  NOT NULL,

    previous_error_code   VARCHAR(100) NOT NULL,

    previous_scheduled_at TIMESTAMPTZ  NOT NULL,

    previous_finished_at  TIMESTAMPTZ  NOT NULL,

    new_scheduled_at      TIMESTAMPTZ  NOT NULL,

    occurred_at           TIMESTAMPTZ  NOT NULL
        DEFAULT clock_timestamp(),

    CONSTRAINT fk_notification_reconciliation_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_notification_reconciliation_notification
        FOREIGN KEY (tenant_id, notification_id)
            REFERENCES notification_outbox (tenant_id, id),

    CONSTRAINT ck_notification_reconciliation_status
        CHECK (previous_status = 'CANCELLED'),

    CONSTRAINT ck_notification_reconciliation_reason
        CHECK (
            previous_error_code IN (
                                    'REMINDER_PREFERENCE_DISABLED',
                                    'REMINDER_SCHEDULE_INVALID'
                )
            ),

    CONSTRAINT ck_notification_reconciliation_schedule
        CHECK (
            new_scheduled_at > occurred_at
            ),

    CONSTRAINT ck_notification_reconciliation_finished
        CHECK (
            previous_finished_at <= occurred_at
            )
);

CREATE INDEX idx_notification_reconciliation_tenant_time
    ON notification_reconciliation_history (
                                            tenant_id,
                                            occurred_at DESC,
                                            id DESC
        );

CREATE INDEX idx_notification_reconciliation_notification
    ON notification_reconciliation_history (
                                            tenant_id,
                                            notification_id,
                                            occurred_at DESC
        );

CREATE INDEX idx_notification_reminder_reconciliation
    ON notification_outbox (
                            tenant_id,
                            channel,
                            reference_id,
                            reference_revision
        ) WHERE event_type = 'BOOKING_REMINDER'
      AND reference_type = 'BOOKING'
      AND status = 'CANCELLED'
      AND attempts = 0;
