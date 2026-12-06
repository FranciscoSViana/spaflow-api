CREATE TABLE financial_payments
(
    id                  UUID PRIMARY KEY        DEFAULT gen_random_uuid(),

    tenant_id           UUID           NOT NULL,

    receivable_id       UUID           NOT NULL,

    amount              NUMERIC(12, 2) NOT NULL,

    method              VARCHAR(30)    NOT NULL,

    source              VARCHAR(20)    NOT NULL DEFAULT 'MANUAL',

    idempotency_key     VARCHAR(128)   NOT NULL,

    request_fingerprint VARCHAR(64)    NOT NULL,

    external_reference  VARCHAR(200),

    provider            VARCHAR(80),

    notes               VARCHAR(1000),

    received_at         TIMESTAMPTZ    NOT NULL,

    created_by          UUID,

    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fin_payment_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_fin_payment_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_fin_payment_receivable
        FOREIGN KEY (tenant_id, receivable_id)
            REFERENCES financial_receivables (tenant_id, id),

    CONSTRAINT fk_fin_payment_actor
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_fin_payment_amount
        CHECK (amount > 0),

    CONSTRAINT ck_fin_payment_method
        CHECK (
            method IN (
                       'PIX',
                       'CASH',
                       'CREDIT_CARD',
                       'DEBIT_CARD',
                       'BANK_TRANSFER',
                       'OTHER'
                )
            ),

    CONSTRAINT ck_fin_payment_source
        CHECK (source IN ('MANUAL', 'ONLINE')),

    CONSTRAINT ck_fin_payment_idempotency
        CHECK (LENGTH(TRIM(idempotency_key)) > 0),

    CONSTRAINT ck_fin_payment_fingerprint
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_fin_payment_source_data
        CHECK (
            (
                source = 'MANUAL'
                AND created_by IS NOT NULL
                AND provider IS NULL
                AND external_reference IS NULL
            )
            OR
            (
                source = 'ONLINE'
                AND provider IS NOT NULL
                AND LENGTH(TRIM(provider)) > 0
                AND external_reference IS NOT NULL
                AND LENGTH(TRIM(external_reference)) > 0
            )
        ),

    CONSTRAINT ck_fin_payment_received_at
        CHECK (received_at <= created_at)
);

CREATE INDEX ix_fin_payment_receivable
    ON financial_payments (
                           tenant_id,
                           receivable_id,
                           received_at
        );

CREATE INDEX ix_fin_payment_received_at
    ON financial_payments (
                           tenant_id,
                           received_at
        );

CREATE UNIQUE INDEX ux_fin_payment_external_reference
    ON financial_payments (
                           tenant_id,
                           provider,
                           external_reference
        ) WHERE source = 'ONLINE';
