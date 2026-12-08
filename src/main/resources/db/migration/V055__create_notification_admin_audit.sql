CREATE TABLE notification_admin_audit
(
    id               UUID PRIMARY KEY,

    tenant_id        UUID        NOT NULL,

    actor_id         UUID        NOT NULL,

    resource_id      UUID        NOT NULL,

    action           VARCHAR(40) NOT NULL,

    event_type       VARCHAR(40) NOT NULL,

    channel          VARCHAR(20) NOT NULL,

    resource_version BIGINT      NOT NULL,

    enabled          BOOLEAN     NOT NULL,

    occurred_at      TIMESTAMPTZ NOT NULL
        DEFAULT clock_timestamp(),

    CONSTRAINT fk_notification_admin_audit_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT ck_notification_admin_audit_action
        CHECK (
            action IN (
            'PREFERENCE_SAVED',
            'TEMPLATE_CREATED',
            'TEMPLATE_ACTIVATED',
            'TEMPLATE_DEACTIVATED'
            )
) ,

    CONSTRAINT ck_notification_admin_audit_event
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

    CONSTRAINT ck_notification_admin_audit_channel
        CHECK (
            channel IN ('EMAIL', 'SMS')
        ),

    CONSTRAINT ck_notification_admin_audit_version
        CHECK (resource_version >= 0)
);

CREATE INDEX idx_notification_admin_audit_tenant_time
    ON notification_admin_audit (
                                 tenant_id,
                                 occurred_at DESC,
                                 id DESC
        );

CREATE INDEX idx_notification_admin_audit_resource
    ON notification_admin_audit (
                                 tenant_id,
                                 resource_id,
                                 occurred_at DESC
        );
