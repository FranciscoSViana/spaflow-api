CREATE TABLE financial_expense_categories
(
    id          UUID         NOT NULL,
    tenant_id   UUID         NOT NULL,
    name        VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_financial_expense_categories
        PRIMARY KEY (id),

    CONSTRAINT uq_financial_expense_categories_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT fk_financial_expense_categories_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT ck_financial_expense_categories_name
        CHECK (
            CHAR_LENGTH(BTRIM(name)) > 0
                AND name = BTRIM(name)
            ),

    CONSTRAINT ck_financial_expense_categories_dates
        CHECK (updated_at >= created_at)
);

CREATE UNIQUE INDEX uq_financial_expense_categories_name
    ON financial_expense_categories (
                                     tenant_id,
                                     LOWER(name)
        );

CREATE INDEX idx_financial_expense_categories_active
    ON financial_expense_categories (
                                     tenant_id,
                                     active,
                                     name
        );


CREATE TABLE financial_expenses
(
    id                     UUID           NOT NULL,
    tenant_id              UUID           NOT NULL,
    category_id            UUID           NOT NULL,

    category_name_snapshot VARCHAR(120)   NOT NULL,
    description            VARCHAR(500)   NOT NULL,
    supplier_name          VARCHAR(200),
    document_reference     VARCHAR(120),
    notes                  VARCHAR(1000),

    amount                 NUMERIC(12, 2) NOT NULL,
    currency               CHAR(3)        NOT NULL DEFAULT 'BRL',

    competence_date        DATE           NOT NULL,
    due_date               DATE           NOT NULL,

    status                 VARCHAR(30)    NOT NULL
                                                   DEFAULT 'PENDING_APPROVAL',

    idempotency_key        VARCHAR(128)   NOT NULL,
    request_fingerprint    VARCHAR(64)    NOT NULL,

    created_by             UUID           NOT NULL,
    approved_by            UUID,
    approved_at            TIMESTAMPTZ,
    cancelled_by           UUID,
    cancelled_at           TIMESTAMPTZ,
    cancellation_reason    VARCHAR(500),

    version                BIGINT         NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ    NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ    NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_financial_expenses
        PRIMARY KEY (id),

    CONSTRAINT uq_financial_expenses_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT uq_financial_expenses_idempotency
        UNIQUE (tenant_id, idempotency_key),

    CONSTRAINT fk_financial_expenses_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_financial_expenses_category
        FOREIGN KEY (tenant_id, category_id)
            REFERENCES financial_expense_categories (tenant_id, id),

    CONSTRAINT fk_financial_expenses_created_by
        FOREIGN KEY (tenant_id, created_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT fk_financial_expenses_approved_by
        FOREIGN KEY (tenant_id, approved_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT fk_financial_expenses_cancelled_by
        FOREIGN KEY (tenant_id, cancelled_by)
            REFERENCES tenant_memberships (tenant_id, user_id),

    CONSTRAINT ck_financial_expenses_amount
        CHECK (amount > 0),

    CONSTRAINT ck_financial_expenses_currency
        CHECK (currency = 'BRL'),

    CONSTRAINT ck_financial_expenses_description
        CHECK (CHAR_LENGTH(BTRIM(description)) > 0),

    CONSTRAINT ck_financial_expenses_category_snapshot
        CHECK (
            CHAR_LENGTH(BTRIM(category_name_snapshot)) > 0
            ),

    CONSTRAINT ck_financial_expenses_status
        CHECK (
            status IN (
                       'PENDING_APPROVAL',
                       'APPROVED',
                       'PARTIALLY_PAID',
                       'PAID',
                       'CANCELLED'
                )
            ),

    CONSTRAINT ck_financial_expenses_idempotency_key
        CHECK (
            CHAR_LENGTH(BTRIM(idempotency_key)) > 0
                AND idempotency_key = BTRIM(idempotency_key)
            ),

    CONSTRAINT ck_financial_expenses_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_financial_expenses_version
        CHECK (version >= 0),

    CONSTRAINT ck_financial_expenses_dates
        CHECK (updated_at >= created_at),

    CONSTRAINT ck_financial_expenses_approval_pair
        CHECK (
            (
                approved_by IS NULL
                AND approved_at IS NULL
            )
            OR
            (
                approved_by IS NOT NULL
                AND approved_at IS NOT NULL
                AND approved_at >= created_at
                AND approved_at <= updated_at
            )
        ),

    CONSTRAINT ck_financial_expenses_approval_status
        CHECK (
            (
                status = 'PENDING_APPROVAL'
                AND approved_at IS NULL
            )
            OR
            (
                status IN (
                    'APPROVED',
                    'PARTIALLY_PAID',
                    'PAID'
                )
                AND approved_at IS NOT NULL
            )
            OR status = 'CANCELLED'
        ),

    CONSTRAINT ck_financial_expenses_cancellation
        CHECK (
            (
                status = 'CANCELLED'
                AND cancelled_by IS NOT NULL
                AND cancelled_at IS NOT NULL
                AND cancellation_reason IS NOT NULL
                AND CHAR_LENGTH(
                    BTRIM(cancellation_reason)
                ) > 0
                AND cancelled_at >= created_at
                AND cancelled_at <= updated_at
                AND (
                    approved_at IS NULL
                    OR cancelled_at >= approved_at
                )
            )
            OR
            (
                status <> 'CANCELLED'
                AND cancelled_by IS NULL
                AND cancelled_at IS NULL
                AND cancellation_reason IS NULL
            )
        )
);

CREATE INDEX idx_financial_expenses_status_due_date
    ON financial_expenses (
                           tenant_id,
                           status,
                           due_date,
                           id
        );

CREATE INDEX idx_financial_expenses_category
    ON financial_expenses (
                           tenant_id,
                           category_id
        );

CREATE INDEX idx_financial_expenses_competence
    ON financial_expenses (
                           tenant_id,
                           competence_date,
                           id
        );

CREATE INDEX idx_financial_expenses_created_at
    ON financial_expenses (
                           tenant_id,
                           created_at DESC,
                           id DESC
        );
