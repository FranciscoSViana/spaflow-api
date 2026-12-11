CREATE TABLE customer_identity_outbox
(
    id                UUID PRIMARY KEY,
    user_id           UUID        NOT NULL,
    purpose           VARCHAR(30) NOT NULL,
    token_hash        VARCHAR(64) NOT NULL,
    encrypted_payload TEXT        NOT NULL,
    key_version       VARCHAR(32) NOT NULL,
    status            VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    attempts          INTEGER     NOT NULL DEFAULT 0,
    created_at        TIMESTAMPTZ NOT NULL,
    expires_at        TIMESTAMPTZ NOT NULL,
    next_attempt_at   TIMESTAMPTZ NOT NULL,
    sent_at           TIMESTAMPTZ,
    lease_id          UUID,
    lease_until       TIMESTAMPTZ,

    CONSTRAINT fk_identity_outbox_account
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id),

    CONSTRAINT fk_identity_outbox_token
        FOREIGN KEY (token_hash)
            REFERENCES customer_account_tokens (token_hash),

    CONSTRAINT uk_identity_outbox_token
        UNIQUE (token_hash),

    CONSTRAINT ck_identity_outbox_purpose
        CHECK (purpose IN (
                           'EMAIL_VERIFICATION',
                           'PASSWORD_RESET'
            )),

    CONSTRAINT ck_identity_outbox_status
        CHECK (status IN (
                          'PENDING',
                          'PROCESSING',
                          'SENT',
                          'FAILED',
                          'CANCELLED'
            )),

    CONSTRAINT ck_identity_outbox_attempts
        CHECK (attempts BETWEEN 0 AND 5),

    CONSTRAINT ck_identity_outbox_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_identity_outbox_lease
        CHECK (
            (
                status = 'PROCESSING'
                    AND lease_id IS NOT NULL
                    AND lease_until IS NOT NULL
                )
                OR
            (
                status <> 'PROCESSING'
                    AND lease_id IS NULL
                    AND lease_until IS NULL
                )
            ),

    CONSTRAINT ck_identity_outbox_sent
        CHECK (
            (status = 'SENT' AND sent_at IS NOT NULL)
                OR
            (status <> 'SENT' AND sent_at IS NULL)
            )
);

CREATE INDEX ix_identity_outbox_pending
    ON customer_identity_outbox (next_attempt_at, created_at) WHERE status = 'PENDING';

CREATE INDEX ix_identity_outbox_processing
    ON customer_identity_outbox (lease_until) WHERE status = 'PROCESSING';

CREATE INDEX ix_identity_outbox_user
    ON customer_identity_outbox (user_id, created_at);
