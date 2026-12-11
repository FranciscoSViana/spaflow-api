CREATE TABLE customer_accounts
(
    user_id    UUID PRIMARY KEY,
    status     VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_customer_account_user
        FOREIGN KEY (user_id)
            REFERENCES users (id),

    CONSTRAINT ck_customer_account_status
        CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE TABLE customer_account_tokens
(
    id                     UUID PRIMARY KEY,
    user_id                UUID        NOT NULL,
    purpose                VARCHAR(30) NOT NULL,
    token_hash             VARCHAR(64) NOT NULL,
    credential_fingerprint VARCHAR(64) NOT NULL,
    created_at             TIMESTAMPTZ NOT NULL,
    expires_at             TIMESTAMPTZ NOT NULL,
    consumed_at            TIMESTAMPTZ,
    revoked_at             TIMESTAMPTZ,

    CONSTRAINT fk_customer_account_token_user
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id),

    CONSTRAINT uk_customer_account_token_hash
        UNIQUE (token_hash),

    CONSTRAINT ck_customer_account_token_purpose
        CHECK (purpose IN (
                           'EMAIL_VERIFICATION',
                           'PASSWORD_RESET'
            )),

    CONSTRAINT ck_customer_account_token_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_customer_account_token_consumption
        CHECK (
            consumed_at IS NULL
                OR (
                consumed_at >= created_at
                    AND consumed_at < expires_at
                )
            ),

    CONSTRAINT ck_customer_account_token_revocation
        CHECK (
            revoked_at IS NULL
                OR revoked_at >= created_at
            ),

    CONSTRAINT ck_customer_account_token_finalization
        CHECK (
            consumed_at IS NULL
                OR revoked_at IS NULL
            )
);

CREATE INDEX ix_customer_account_tokens_user
    ON customer_account_tokens (user_id, purpose);

CREATE INDEX ix_customer_account_tokens_expiration
    ON customer_account_tokens (expires_at);

CREATE UNIQUE INDEX ux_customer_account_active_token
    ON customer_account_tokens (user_id, purpose) WHERE consumed_at IS NULL
      AND revoked_at IS NULL;
