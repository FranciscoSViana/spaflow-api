CREATE TABLE otp_notification_outbox
(
    id                     UUID PRIMARY KEY,
    tenant_id              UUID        NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,
    verification_id        UUID        NOT NULL,
    channel                VARCHAR(10) NOT NULL,
    encrypted_payload      TEXT        NOT NULL,
    encryption_key_version VARCHAR(32) NOT NULL,
    status                 VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    attempts               INTEGER     NOT NULL DEFAULT 0,
    max_attempts           INTEGER     NOT NULL DEFAULT 5,
    next_attempt_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    locked_until           TIMESTAMPTZ,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    sent_at                TIMESTAMPTZ,
    expires_at             TIMESTAMPTZ NOT NULL,
    last_error_code        VARCHAR(64),

    CONSTRAINT fk_otp_outbox_verification
        FOREIGN KEY (tenant_id, verification_id)
            REFERENCES public_customer_verifications (tenant_id, id),

    CONSTRAINT ck_otp_outbox_channel
        CHECK (channel IN ('EMAIL', 'SMS')),

    CONSTRAINT ck_otp_outbox_status
        CHECK (status IN (
                          'PENDING', 'PROCESSING',
                          'SENT', 'FAILED', 'CANCELLED'
            )),

    CONSTRAINT ck_otp_outbox_attempts
        CHECK (
            attempts >= 0
                AND max_attempts BETWEEN 1 AND 20
                AND attempts <= max_attempts
            ),

    CONSTRAINT ck_otp_outbox_payload
        CHECK (length(encrypted_payload) > 0)
);

CREATE INDEX ix_otp_outbox_dispatch
    ON otp_notification_outbox (
                                next_attempt_at, created_at
        ) WHERE status IN ('PENDING', 'PROCESSING');

CREATE INDEX ix_otp_outbox_verification
    ON otp_notification_outbox (
                                tenant_id, verification_id, created_at DESC
        );

CREATE INDEX ix_otp_outbox_cleanup
    ON otp_notification_outbox (created_at);
