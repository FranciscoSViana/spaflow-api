CREATE TABLE customer_account_link_authorizations
(
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    tenant_id   UUID        NOT NULL,
    customer_id UUID        NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    proof_type  VARCHAR(30) NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL,
    expires_at  TIMESTAMPTZ NOT NULL,
    consumed_at TIMESTAMPTZ,
    revoked_at  TIMESTAMPTZ,

    CONSTRAINT pk_customer_link_authorizations
        PRIMARY KEY (id),

    CONSTRAINT uk_customer_link_authorization_hash
        UNIQUE (token_hash),

    CONSTRAINT fk_customer_link_authorization_account
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id),

    CONSTRAINT fk_customer_link_authorization_customer
        FOREIGN KEY (tenant_id, customer_id)
            REFERENCES customers (tenant_id, id),

    CONSTRAINT ck_customer_link_authorization_hash
        CHECK (token_hash ~ '^[a-f0-9]{64}$'
) ,

    CONSTRAINT ck_customer_link_authorization_proof
        CHECK (
            proof_type IN (
                'VERIFIED_CONTACTS',
                'AUTHORIZED_REVIEW'
            )
        ),

    CONSTRAINT ck_customer_link_authorization_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_customer_link_authorization_consumption
        CHECK (
            consumed_at IS NULL
            OR (
                consumed_at >= created_at
                AND consumed_at < expires_at
            )
        ),

    CONSTRAINT ck_customer_link_authorization_revocation
        CHECK (
            revoked_at IS NULL
            OR revoked_at >= created_at
        ),

    CONSTRAINT ck_customer_link_authorization_terminal
        CHECK (
            consumed_at IS NULL
            OR revoked_at IS NULL
        )
);

CREATE UNIQUE INDEX ux_customer_link_authorization_pending
    ON customer_account_link_authorizations (
                                             user_id,
                                             tenant_id
        ) WHERE consumed_at IS NULL
      AND revoked_at IS NULL;

CREATE INDEX ix_customer_link_authorization_expiration
    ON customer_account_link_authorizations (expires_at);
