-- SpaFlow - Identity & Security
-- Migration V2

CREATE TABLE users
(
    id                UUID PRIMARY KEY      DEFAULT gen_random_uuid(),
    email             VARCHAR(254) NOT NULL,
    password_hash     TEXT         NOT NULL,
    full_name         VARCHAR(150) NOT NULL,
    status            VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'BLOCKED', 'DISABLED')),
    email_verified_at TIMESTAMPTZ,
    created_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT ck_users_email_not_blank
        CHECK (length(trim(email)) > 0),

    CONSTRAINT ck_users_name_not_blank
        CHECK (length(trim(full_name)) > 0)
);

-- E-mails são únicos independentemente de maiúsculas/minúsculas.
CREATE UNIQUE INDEX ux_users_email_normalized
    ON users (lower(email));

CREATE TABLE platform_administrators
(
    user_id    UUID PRIMARY KEY REFERENCES users (id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE tenant_memberships
(
    id         UUID PRIMARY KEY     DEFAULT gen_random_uuid(),
    tenant_id  UUID        NOT NULL REFERENCES tenants (id) ON DELETE RESTRICT,
    user_id    UUID        NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    role       VARCHAR(30) NOT NULL
        CHECK (role IN (
                        'TENANT_OWNER',
                        'TENANT_ADMIN',
                        'TENANT_STAFF'
            )),

    status     VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'REVOKED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT uk_tenant_memberships_tenant_user
        UNIQUE (tenant_id, user_id)
);

CREATE INDEX ix_tenant_memberships_user
    ON tenant_memberships (user_id);

CREATE INDEX ix_tenant_memberships_tenant_status
    ON tenant_memberships (tenant_id, status);

CREATE TABLE refresh_sessions
(
    id                     UUID PRIMARY KEY     DEFAULT gen_random_uuid(),
    user_id                UUID        NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    tenant_id              UUID REFERENCES tenants (id) ON DELETE RESTRICT,
    token_hash             CHAR(64)    NOT NULL UNIQUE,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT now(),
    expires_at             TIMESTAMPTZ NOT NULL,
    revoked_at             TIMESTAMPTZ,
    replaced_by_session_id UUID REFERENCES refresh_sessions (id),

    CONSTRAINT ck_refresh_sessions_expiry
        CHECK (expires_at > created_at)
);

CREATE INDEX ix_refresh_sessions_user
    ON refresh_sessions (user_id);

CREATE INDEX ix_refresh_sessions_active
    ON refresh_sessions (expires_at) WHERE revoked_at IS NULL;

CREATE TABLE security_audit_events
(
    id         UUID PRIMARY KEY     DEFAULT gen_random_uuid(),
    user_id    UUID        REFERENCES users (id) ON DELETE SET NULL,
    tenant_id  UUID        REFERENCES tenants (id) ON DELETE SET NULL,
    event_type VARCHAR(80) NOT NULL,
    outcome    VARCHAR(20) NOT NULL
        CHECK (outcome IN ('SUCCESS', 'FAILURE')),
    ip_address INET,
    user_agent VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_security_audit_events_user_created
    ON security_audit_events (user_id, created_at DESC);

CREATE INDEX ix_security_audit_events_tenant_created
    ON security_audit_events (tenant_id, created_at DESC);
