CREATE TABLE financial_expense_reversals
(
    id                  UUID           NOT NULL,
    tenant_id           UUID           NOT NULL,
    payment_id          UUID           NOT NULL,

    amount              NUMERIC(12, 2) NOT NULL,
    reason              VARCHAR(500)   NOT NULL,

    idempotency_key     VARCHAR(128)   NOT NULL,
    request_fingerprint VARCHAR(64)    NOT NULL,

    reversed_at         TIMESTAMPTZ    NOT NULL,
    created_by          UUID           NOT NULL,
    created_at          TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_financial_expense_reversals
        PRIMARY KEY (id),

    CONSTRAINT uq_financial_expense_reversals_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_financial_expense_reversals_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_financial_expense_reversals_payment
        FOREIGN KEY (tenant_id, payment_id)
            REFERENCES financial_expense_payments (tenant_id, id),

    CONSTRAINT fk_financial_expense_reversals_actor
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_financial_expense_reversals_amount
        CHECK (amount > 0),

    CONSTRAINT ck_financial_expense_reversals_reason
        CHECK (
            CHAR_LENGTH(BTRIM(reason)) > 0
            ),

    CONSTRAINT ck_financial_expense_reversals_key
        CHECK (
            CHAR_LENGTH(BTRIM(idempotency_key)) > 0
                AND idempotency_key = BTRIM(idempotency_key)
            ),

    CONSTRAINT ck_financial_expense_reversals_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_financial_expense_reversals_dates
        CHECK (reversed_at <= created_at)
);

CREATE INDEX idx_financial_expense_reversals_payment
    ON financial_expense_reversals (
                                    tenant_id,
                                    payment_id,
                                    reversed_at DESC,
                                    id DESC
        );

CREATE INDEX idx_financial_expense_reversals_cash_flow
    ON financial_expense_reversals (
                                    tenant_id,
                                    reversed_at,
                                    id
        );


CREATE TABLE financial_expense_history
(
    id                  UUID         NOT NULL,
    tenant_id           UUID         NOT NULL,
    expense_id          UUID         NOT NULL,

    event_type          VARCHAR(40)  NOT NULL,
    previous_status     VARCHAR(30),
    new_status          VARCHAR(30)  NOT NULL,

    payment_id          UUID,
    reversal_id         UUID,

    reason              VARCHAR(500),

    idempotency_key     VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64)  NOT NULL,

    expense_version     BIGINT       NOT NULL,

    actor_id            UUID         NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_financial_expense_history
        PRIMARY KEY (id),

    CONSTRAINT uq_financial_expense_history_version
        UNIQUE (
                tenant_id,
                expense_id,
                expense_version
            ),

    CONSTRAINT uq_financial_expense_history_operation
        UNIQUE (
                tenant_id,
                event_type,
                idempotency_key
            ),

    CONSTRAINT fk_financial_expense_history_expense
        FOREIGN KEY (tenant_id, expense_id)
            REFERENCES financial_expenses (tenant_id, id),

    CONSTRAINT fk_financial_expense_history_payment
        FOREIGN KEY (tenant_id, payment_id)
            REFERENCES financial_expense_payments (tenant_id, id),

    CONSTRAINT fk_financial_expense_history_reversal
        FOREIGN KEY (tenant_id, reversal_id)
            REFERENCES financial_expense_reversals (tenant_id, id),

    CONSTRAINT fk_financial_expense_history_actor
        FOREIGN KEY (tenant_id, actor_id)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_financial_expense_history_event
        CHECK (
            event_type IN (
                           'CREATED',
                           'APPROVED',
                           'PAYMENT_REGISTERED',
                           'PAYMENT_REVERSED',
                           'CANCELLED'
                )
            ),

    CONSTRAINT ck_financial_expense_history_previous_status
        CHECK (
            previous_status IS NULL
                OR previous_status IN (
                                       'PENDING_APPROVAL',
                                       'APPROVED',
                                       'PARTIALLY_PAID',
                                       'PAID',
                                       'CANCELLED'
                )
            ),

    CONSTRAINT ck_financial_expense_history_new_status
        CHECK (
            new_status IN (
                           'PENDING_APPROVAL',
                           'APPROVED',
                           'PARTIALLY_PAID',
                           'PAID',
                           'CANCELLED'
                )
            ),

    CONSTRAINT ck_financial_expense_history_transition
        CHECK (
            (
                event_type = 'CREATED'
                    AND previous_status IS NULL
                    AND new_status = 'PENDING_APPROVAL'
                    AND expense_version = 0
                )
                OR
            (
                event_type = 'APPROVED'
                    AND previous_status IS NOT NULL
                    AND previous_status = 'PENDING_APPROVAL'
                    AND new_status = 'APPROVED'
                    AND expense_version > 0
                )
                OR
            (
                event_type = 'PAYMENT_REGISTERED'
                    AND previous_status IS NOT NULL
                    AND previous_status IN (
                                            'APPROVED',
                                            'PARTIALLY_PAID'
                    )
                    AND new_status IN (
                                       'PARTIALLY_PAID',
                                       'PAID'
                    )
                    AND expense_version > 0
                )
                OR
            (
                event_type = 'PAYMENT_REVERSED'
                    AND previous_status IS NOT NULL
                    AND previous_status IN (
                                            'PARTIALLY_PAID',
                                            'PAID'
                    )
                    AND new_status IN (
                                       'APPROVED',
                                       'PARTIALLY_PAID'
                    )
                    AND expense_version > 0
                )
                OR
            (
                event_type = 'CANCELLED'
                    AND previous_status IS NOT NULL
                    AND previous_status IN (
                                            'PENDING_APPROVAL',
                                            'APPROVED'
                    )
                    AND new_status = 'CANCELLED'
                    AND expense_version > 0
                )
            ),

    CONSTRAINT ck_financial_expense_history_references
        CHECK (
            (
                event_type = 'PAYMENT_REGISTERED'
                    AND payment_id IS NOT NULL
                    AND reversal_id IS NULL
                )
                OR
            (
                event_type = 'PAYMENT_REVERSED'
                    AND payment_id IS NOT NULL
                    AND reversal_id IS NOT NULL
                )
                OR
            (
                event_type IN (
                               'CREATED',
                               'APPROVED',
                               'CANCELLED'
                    )
                    AND payment_id IS NULL
                    AND reversal_id IS NULL
                )
            ),

    CONSTRAINT ck_financial_expense_history_reason
        CHECK (
            event_type NOT IN (
                               'PAYMENT_REVERSED',
                               'CANCELLED'
                )
                OR (
                reason IS NOT NULL
                    AND CHAR_LENGTH(BTRIM(reason)) > 0
                )
            ),

    CONSTRAINT ck_financial_expense_history_key
        CHECK (
            CHAR_LENGTH(BTRIM(idempotency_key)) > 0
                AND idempotency_key = BTRIM(idempotency_key)
            ),

    CONSTRAINT ck_financial_expense_history_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_financial_expense_history_version
        CHECK (expense_version >= 0)
);

CREATE INDEX idx_financial_expense_history_expense
    ON financial_expense_history (
                                  tenant_id,
                                  expense_id,
                                  expense_version DESC
        );


-- Garante que o pagamento referenciado pelo histórico
-- pertence à mesma despesa.

ALTER TABLE financial_expense_payments
    ADD CONSTRAINT uq_expense_payment_history_reference
        UNIQUE (tenant_id, expense_id, id);

ALTER TABLE financial_expense_history
    ADD CONSTRAINT fk_expense_history_payment_expense
        FOREIGN KEY (tenant_id, expense_id, payment_id)
            REFERENCES financial_expense_payments (
                                                   tenant_id,
                                                   expense_id,
                                                   id
                );


-- Garante que a reversão referenciada pelo histórico
-- pertence ao pagamento informado.

ALTER TABLE financial_expense_reversals
    ADD CONSTRAINT uq_expense_reversal_history_reference
        UNIQUE (tenant_id, payment_id, id);

ALTER TABLE financial_expense_history
    ADD CONSTRAINT fk_expense_history_reversal_payment
        FOREIGN KEY (tenant_id, payment_id, reversal_id)
            REFERENCES financial_expense_reversals (
                                                    tenant_id,
                                                    payment_id,
                                                    id
                );
