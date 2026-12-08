CREATE TABLE notification_outbox
(
    id                     UUID PRIMARY KEY,

    tenant_id              UUID         NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    event_type             VARCHAR(40)  NOT NULL,
    channel                VARCHAR(10)  NOT NULL,

    reference_type         VARCHAR(30)  NOT NULL,
    reference_id           UUID         NOT NULL,
    reference_revision     BIGINT,

    template_id            UUID         NOT NULL,

    idempotency_key        VARCHAR(128) NOT NULL,

    encrypted_payload      TEXT         NOT NULL,
    encryption_key_version VARCHAR(32)  NOT NULL,

    status                 VARCHAR(20)  NOT NULL DEFAULT 'PENDING',

    attempts               INTEGER      NOT NULL DEFAULT 0,
    max_attempts           INTEGER      NOT NULL DEFAULT 5,

    scheduled_at           TIMESTAMPTZ  NOT NULL,
    next_attempt_at        TIMESTAMPTZ  NOT NULL,
    expires_at             TIMESTAMPTZ  NOT NULL,

    claim_token            UUID,
    locked_until           TIMESTAMPTZ,

    sent_at                TIMESTAMPTZ,
    finished_at            TIMESTAMPTZ,

    last_error_code        VARCHAR(64),

    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ux_notification_outbox_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ux_notification_outbox_idempotency
        UNIQUE (
                tenant_id,
                event_type,
                channel,
                idempotency_key
            ),

    CONSTRAINT fk_notification_outbox_template
        FOREIGN KEY (
                     tenant_id,
                     template_id,
                     event_type,
                     channel
            )
            REFERENCES notification_templates (
                                               tenant_id,
                                               id,
                                               event_type,
                                               channel
                )
            ON DELETE RESTRICT,

    CONSTRAINT ck_notification_outbox_event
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

    CONSTRAINT ck_notification_outbox_channel
        CHECK (channel IN ('EMAIL', 'SMS')),

    CONSTRAINT ck_notification_outbox_reference
        CHECK (
            (
                event_type IN (
                               'BOOKING_REQUESTED',
                               'BOOKING_CONFIRMED',
                               'BOOKING_CANCELLED',
                               'BOOKING_RESCHEDULED',
                               'BOOKING_REMINDER'
                    )
                    AND reference_type = 'BOOKING'
                    AND reference_revision IS NOT NULL
                    AND reference_revision >= 0
                )
                OR
            (
                event_type = 'PAYMENT_RECEIVED'
                    AND reference_type = 'PAYMENT'
                    AND reference_revision IS NULL
                )
                OR
            (
                event_type = 'PAYMENT_REFUNDED'
                    AND reference_type = 'REFUND'
                    AND reference_revision IS NULL
                )
            ),

    CONSTRAINT ck_notification_outbox_idempotency
        CHECK (length(btrim(idempotency_key)) > 0),

    CONSTRAINT ck_notification_outbox_payload
        CHECK (
            length(btrim(encrypted_payload)) > 0
                AND length(encrypted_payload) <= 65536
                AND length(btrim(encryption_key_version)) > 0
            ),

    CONSTRAINT ck_notification_outbox_status
        CHECK (
            status IN (
                       'PENDING',
                       'PROCESSING',
                       'RETRY',
                       'SENT',
                       'FAILED',
                       'CANCELLED'
                )
            ),

    CONSTRAINT ck_notification_outbox_attempts
        CHECK (
            attempts >= 0
                AND max_attempts BETWEEN 1 AND 20
                AND attempts <= max_attempts
                AND (
                status NOT IN ('PENDING', 'RETRY')
                    OR attempts < max_attempts
                )
                AND (
                status <> 'PENDING'
                    OR attempts = 0
                )
                AND (
                status NOT IN ('PROCESSING', 'RETRY', 'SENT')
                    OR attempts > 0
                )
            ),

    CONSTRAINT ck_notification_outbox_claim
        CHECK (
            (
                status = 'PROCESSING'
                    AND claim_token IS NOT NULL
                    AND locked_until IS NOT NULL
                )
                OR
            (
                status <> 'PROCESSING'
                    AND claim_token IS NULL
                    AND locked_until IS NULL
                )
            ),

    CONSTRAINT ck_notification_outbox_finished
        CHECK (
            (
                status IN ('SENT', 'FAILED', 'CANCELLED')
                    AND finished_at IS NOT NULL
                )
                OR
            (
                status IN ('PENDING', 'PROCESSING', 'RETRY')
                    AND finished_at IS NULL
                )
            ),

    CONSTRAINT ck_notification_outbox_sent
        CHECK (
            (
                status = 'SENT'
                    AND sent_at IS NOT NULL
                    AND sent_at = finished_at
                )
                OR
            (
                status <> 'SENT'
                    AND sent_at IS NULL
                )
            ),

    CONSTRAINT ck_notification_outbox_error
        CHECK (
            (
                status IN ('FAILED', 'CANCELLED', 'RETRY')
                    AND last_error_code IS NOT NULL
                )
                OR
            (
                status IN ('PENDING', 'SENT')
                    AND last_error_code IS NULL
                )
                OR status = 'PROCESSING'
            ),

    CONSTRAINT ck_notification_outbox_error_format
        CHECK (
            last_error_code IS NULL
                OR last_error_code ~ '^[A-Z0-9_]{1,64}$'
) ,

    CONSTRAINT ck_notification_outbox_dates
        CHECK (
            scheduled_at >= created_at
            AND next_attempt_at >= scheduled_at
            AND expires_at > scheduled_at
            AND updated_at >= created_at
            AND (
                finished_at IS NULL
                OR finished_at >= created_at
            )
            AND (
                status NOT IN ('PENDING', 'RETRY')
                OR next_attempt_at < expires_at
            )
        )
);

CREATE INDEX ix_notification_outbox_dispatch
    ON notification_outbox (
                            next_attempt_at,
                            created_at,
                            id
        ) WHERE status IN ('PENDING', 'RETRY');

CREATE INDEX ix_notification_outbox_expired_claim
    ON notification_outbox (
                            locked_until,
                            id
        ) WHERE status = 'PROCESSING';

CREATE INDEX ix_notification_outbox_expiration
    ON notification_outbox (
                            expires_at,
                            id
        ) WHERE status IN ('PENDING', 'RETRY');

CREATE INDEX ix_notification_outbox_tenant_history
    ON notification_outbox (
                            tenant_id,
                            created_at DESC,
                            id DESC
        );

CREATE INDEX ix_notification_outbox_reference
    ON notification_outbox (
                            tenant_id,
                            reference_type,
                            reference_id,
                            reference_revision
        );

CREATE INDEX ix_notification_outbox_tenant_status
    ON notification_outbox (
                            tenant_id,
                            status,
                            created_at DESC,
                            id DESC
        );
