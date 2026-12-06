CREATE TABLE financial_receivables
(
    id              UUID PRIMARY KEY        DEFAULT gen_random_uuid(),

    tenant_id       UUID           NOT NULL,

    appointment_id  UUID           NOT NULL,

    original_amount NUMERIC(12, 2) NOT NULL,

    discount_amount NUMERIC(12, 2)
                                   NOT NULL DEFAULT 0,

    currency        CHAR(3)        NOT NULL DEFAULT 'BRL',

    status          VARCHAR(30)    NOT NULL DEFAULT 'OPEN',

    version         BIGINT         NOT NULL DEFAULT 0,

    created_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    updated_at      TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fin_receivable_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_fin_receivable_appointment
        UNIQUE (tenant_id, appointment_id),

    CONSTRAINT fk_fin_receivable_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_fin_receivable_appointment
        FOREIGN KEY (tenant_id, appointment_id)
            REFERENCES appointments (tenant_id, id),

    CONSTRAINT ck_fin_receivable_original
        CHECK (original_amount >= 0),

    CONSTRAINT ck_fin_receivable_discount
        CHECK (
            discount_amount >= 0
                AND discount_amount <= original_amount
            ),

    CONSTRAINT ck_fin_receivable_currency
        CHECK (currency = 'BRL'),

    CONSTRAINT ck_fin_receivable_status
        CHECK (
            status IN (
                       'OPEN',
                       'PARTIALLY_PAID',
                       'PAID',
                       'CANCELLED'
                )
            ),

    CONSTRAINT ck_fin_receivable_version
        CHECK (version >= 0),

    CONSTRAINT ck_fin_receivable_timestamps
        CHECK (updated_at >= created_at)
);

CREATE INDEX ix_fin_receivable_tenant_status
    ON financial_receivables (
                              tenant_id,
                              status,
                              created_at
        );

CREATE INDEX ix_fin_receivable_tenant_created
    ON financial_receivables (
                              tenant_id,
                              created_at
        );
