CREATE TABLE financial_expense_payments
(
    id                  UUID           NOT NULL,
    tenant_id           UUID           NOT NULL,
    expense_id          UUID           NOT NULL,

    amount              NUMERIC(12, 2) NOT NULL,
    method              VARCHAR(30)    NOT NULL,

    idempotency_key     VARCHAR(128)   NOT NULL,
    request_fingerprint VARCHAR(64)    NOT NULL,

    notes               VARCHAR(1000),
    paid_at             TIMESTAMPTZ    NOT NULL,

    created_by          UUID           NOT NULL,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_financial_expense_payments
        PRIMARY KEY (id),

    CONSTRAINT uq_financial_expense_payments_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_financial_expense_payments_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_financial_expense_payments_expense
        FOREIGN KEY (tenant_id, expense_id)
            REFERENCES financial_expenses (tenant_id, id),

    CONSTRAINT fk_financial_expense_payments_actor
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_financial_expense_payments_amount
        CHECK (amount > 0),

    CONSTRAINT ck_financial_expense_payments_method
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

    CONSTRAINT ck_financial_expense_payments_key
        CHECK (
            CHAR_LENGTH(BTRIM(idempotency_key)) > 0
                AND idempotency_key = BTRIM(idempotency_key)
            ),

    CONSTRAINT ck_financial_expense_payments_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_financial_expense_payments_dates
        CHECK (paid_at <= created_at)
);

CREATE INDEX idx_financial_expense_payments_expense
    ON financial_expense_payments (
                                   tenant_id,
                                   expense_id,
                                   paid_at DESC,
                                   id DESC
        );

CREATE INDEX idx_financial_expense_payments_cash_flow
    ON financial_expense_payments (
                                   tenant_id,
                                   paid_at,
                                   id
        );
