CREATE TABLE financial_refunds
(
    id                  UUID PRIMARY KEY        DEFAULT gen_random_uuid(),

    tenant_id           UUID           NOT NULL,

    payment_id          UUID           NOT NULL,

    amount              NUMERIC(12, 2) NOT NULL,

    reason              VARCHAR(500)   NOT NULL,

    source              VARCHAR(20)    NOT NULL DEFAULT 'MANUAL',

    idempotency_key     VARCHAR(128)   NOT NULL,

    request_fingerprint VARCHAR(64)    NOT NULL,

    provider            VARCHAR(80),

    external_reference  VARCHAR(200),

    refunded_at         TIMESTAMPTZ    NOT NULL,

    created_by          UUID,

    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fin_refund_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_fin_refund_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_fin_refund_payment
        FOREIGN KEY (tenant_id, payment_id)
            REFERENCES financial_payments (tenant_id, id),

    CONSTRAINT fk_fin_refund_actor
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_fin_refund_amount
        CHECK (amount > 0),

    CONSTRAINT ck_fin_refund_reason
        CHECK (LENGTH(TRIM(reason)) > 0),

    CONSTRAINT ck_fin_refund_source
        CHECK (source IN ('MANUAL', 'ONLINE')),

    CONSTRAINT ck_fin_refund_idempotency
        CHECK (LENGTH(TRIM(idempotency_key)) > 0),

    CONSTRAINT ck_fin_refund_fingerprint
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_fin_refund_source_data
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

    CONSTRAINT ck_fin_refund_refunded_at
        CHECK (refunded_at <= created_at)
);

CREATE INDEX ix_fin_refund_payment
    ON financial_refunds (
                          tenant_id,
                          payment_id,
                          refunded_at
        );

CREATE INDEX ix_fin_refund_refunded_at
    ON financial_refunds (
                          tenant_id,
                          refunded_at
        );

CREATE UNIQUE INDEX ux_fin_refund_external_reference
    ON financial_refunds (
                          tenant_id,
                          provider,
                          external_reference
        ) WHERE source = 'ONLINE';
