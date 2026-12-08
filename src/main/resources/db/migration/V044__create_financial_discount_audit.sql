CREATE TABLE financial_discount_audit
(
    id                  UUID PRIMARY KEY        DEFAULT gen_random_uuid(),

    tenant_id           UUID           NOT NULL,

    receivable_id       UUID           NOT NULL,

    previous_discount   NUMERIC(12, 2) NOT NULL,

    new_discount        NUMERIC(12, 2) NOT NULL,

    reason              VARCHAR(500)   NOT NULL,

    idempotency_key     VARCHAR(128)   NOT NULL,

    request_fingerprint VARCHAR(64)    NOT NULL,

    created_by          UUID           NOT NULL,

    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT uq_fin_discount_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_fin_discount_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_fin_discount_receivable
        FOREIGN KEY (tenant_id, receivable_id)
            REFERENCES financial_receivables (tenant_id, id),

    CONSTRAINT fk_fin_discount_actor
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_fin_discount_previous
        CHECK (previous_discount >= 0),

    CONSTRAINT ck_fin_discount_new
        CHECK (new_discount >= 0),

    CONSTRAINT ck_fin_discount_reason
        CHECK (LENGTH(TRIM(reason)) > 0),

    CONSTRAINT ck_fin_discount_idempotency
        CHECK (LENGTH(TRIM(idempotency_key)) > 0),

    CONSTRAINT ck_fin_discount_fingerprint
        CHECK (request_fingerprint ~ '^[0-9a-f]{64}$'
)
    );

CREATE INDEX ix_fin_discount_receivable
    ON financial_discount_audit (
                                 tenant_id,
                                 receivable_id,
                                 created_at
        );
