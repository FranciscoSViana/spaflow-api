-- SpaFlow
-- V5: Gestão de clientes
-- PostgreSQL 17

CREATE TABLE customers
(
    id         UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    tenant_id  UUID         NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    full_name  VARCHAR(150) NOT NULL,

    phone      VARCHAR(20)  NOT NULL,

    email      VARCHAR(254),

    notes      TEXT,

    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),

    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_customers_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uk_customers_tenant_phone
        UNIQUE (tenant_id, phone),

    CONSTRAINT ck_customers_name_not_blank
        CHECK (length(trim(full_name)) > 0),

    CONSTRAINT ck_customers_phone_not_blank
        CHECK (length(trim(phone)) > 0),

    CONSTRAINT ck_customers_email_not_blank
        CHECK (
            email IS NULL
                OR length(trim(email)) > 0
            )
);

CREATE INDEX ix_customers_tenant_name
    ON customers (tenant_id, full_name);

CREATE INDEX ix_customers_tenant_created
    ON customers (tenant_id, created_at DESC);
