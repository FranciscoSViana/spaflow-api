CREATE TABLE tenant_login_selections
(
    id                     UUID PRIMARY KEY,
    user_id                UUID         NOT NULL,
    token_hash             VARCHAR(128) NOT NULL,
    credential_fingerprint VARCHAR(128) NOT NULL,
    created_at             TIMESTAMPTZ  NOT NULL,
    expires_at             TIMESTAMPTZ  NOT NULL,
    consumed_at            TIMESTAMPTZ,

    CONSTRAINT fk_tenant_login_selection_user
        FOREIGN KEY (user_id)
            REFERENCES users (id),

    CONSTRAINT uk_tenant_login_selection_token
        UNIQUE (token_hash),

    CONSTRAINT ck_tenant_login_selection_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_tenant_login_selection_consumption
        CHECK (
            consumed_at IS NULL
                OR (
                consumed_at >= created_at
                    AND consumed_at < expires_at
                )
            )
);

CREATE TABLE tenant_login_selection_options
(
    selection_id UUID NOT NULL,
    tenant_id    UUID NOT NULL,

    CONSTRAINT pk_tenant_login_selection_options
        PRIMARY KEY (selection_id, tenant_id),

    CONSTRAINT fk_tenant_login_option_selection
        FOREIGN KEY (selection_id)
            REFERENCES tenant_login_selections (id)
            ON DELETE CASCADE,

    CONSTRAINT fk_tenant_login_option_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id)
);

CREATE INDEX idx_tenant_login_selection_user
    ON tenant_login_selections (user_id);

CREATE INDEX idx_tenant_login_selection_expiration
    ON tenant_login_selections (expires_at);
