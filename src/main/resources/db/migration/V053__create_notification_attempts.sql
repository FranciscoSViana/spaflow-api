CREATE TABLE notification_attempts
(
    id              UUID PRIMARY KEY,

    tenant_id       UUID        NOT NULL,
    notification_id UUID        NOT NULL,

    attempt_number  INTEGER     NOT NULL,
    claim_token     UUID        NOT NULL,

    outcome         VARCHAR(30) NOT NULL,

    error_code      VARCHAR(64),

    started_at      TIMESTAMPTZ NOT NULL,
    finished_at     TIMESTAMPTZ NOT NULL,

    CONSTRAINT fk_notification_attempts_notification
        FOREIGN KEY (
                     tenant_id,
                     notification_id
            )
            REFERENCES notification_outbox (
                                            tenant_id,
                                            id
                )
            ON DELETE RESTRICT,

    CONSTRAINT ux_notification_attempts_number
        UNIQUE (
                tenant_id,
                notification_id,
                attempt_number
            ),

    CONSTRAINT ux_notification_attempts_claim
        UNIQUE (
                tenant_id,
                notification_id,
                claim_token
            ),

    CONSTRAINT ck_notification_attempts_number
        CHECK (attempt_number BETWEEN 1 AND 20),

    CONSTRAINT ck_notification_attempts_outcome
        CHECK (
            outcome IN (
                        'SENT',
                        'RETRYABLE_FAILURE',
                        'PERMANENT_FAILURE',
                        'LEASE_EXPIRED',
                        'CANCELLED'
                )
            ),

    CONSTRAINT ck_notification_attempts_error
        CHECK (
            (
                outcome = 'SENT'
                    AND error_code IS NULL
                )
                OR
            (
                outcome <> 'SENT'
                    AND error_code IS NOT NULL
                )
            ),

    CONSTRAINT ck_notification_attempts_error_format
        CHECK (
            error_code IS NULL
                OR error_code ~ '^[A-Z0-9_]{1,64}$'
) ,

    CONSTRAINT ck_notification_attempts_dates
        CHECK (finished_at >= started_at)
);

CREATE INDEX ix_notification_attempts_history
    ON notification_attempts (
                              tenant_id,
                              notification_id,
                              attempt_number DESC
        );

CREATE INDEX ix_notification_attempts_tenant_outcome
    ON notification_attempts (
                              tenant_id,
                              outcome,
                              finished_at DESC
        );
