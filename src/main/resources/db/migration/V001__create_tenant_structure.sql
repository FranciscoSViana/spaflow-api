-- SpaFlow
-- V1: Estrutura inicial de tenants
-- PostgreSQL 17

CREATE TABLE tenants
(
    id         UUID PRIMARY KEY      DEFAULT gen_random_uuid(),
    name       VARCHAR(150) NOT NULL,
    slug       VARCHAR(100) NOT NULL UNIQUE,
    status     VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE'
        CHECK (
            status IN (
                       'TRIAL',
                       'ACTIVE',
                       'SUSPENDED',
                       'CANCELLED'
                )
            ),

    timezone   VARCHAR(60)  NOT NULL DEFAULT 'America/Sao_Paulo',
    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE tenant_settings
(
    tenant_id           UUID PRIMARY KEY REFERENCES tenants (id),
    public_name         VARCHAR(150) NOT NULL,
    logo_url            TEXT,
    primary_color       CHAR(7),
    secondary_color     CHAR(7),
    whatsapp_phone      VARCHAR(20),
    contact_email       VARCHAR(254),
    address_json        JSONB        NOT NULL DEFAULT '{}'::jsonb,
    booking_policy_json JSONB        NOT NULL DEFAULT '{}'::jsonb,
    payment_policy      VARCHAR(20)  NOT NULL DEFAULT 'NONE'
        CHECK (
            payment_policy IN (
                               'NONE',
                               'DEPOSIT',
                               'FULL'
                )
            ),

    pending_ttl_minutes INTEGER      NOT NULL DEFAULT 30
        CHECK (
            pending_ttl_minutes BETWEEN 5 AND 1440
            ),

    updated_at          TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE tenant_domains
(
    id          UUID PRIMARY KEY      DEFAULT gen_random_uuid(),
    tenant_id   UUID         NOT NULL REFERENCES tenants (id),
    hostname    VARCHAR(253) NOT NULL UNIQUE,
    is_primary  BOOLEAN      NOT NULL DEFAULT false,
    verified_at TIMESTAMPTZ,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX ix_tenant_domains_tenant
    ON tenant_domains (tenant_id);

CREATE UNIQUE INDEX ux_tenant_domains_primary
    ON tenant_domains (tenant_id) WHERE is_primary = true;
