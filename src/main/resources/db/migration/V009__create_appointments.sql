CREATE
EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE appointments
(
    id                             UUID PRIMARY KEY,

    tenant_id                      UUID           NOT NULL,
    customer_id                    UUID           NOT NULL,
    professional_id                UUID           NOT NULL,
    service_id                     UUID           NOT NULL,

    start_at                       TIMESTAMPTZ    NOT NULL,
    end_at                         TIMESTAMPTZ    NOT NULL,

    -- Inclui buffers antes e depois do atendimento.
    occupied_start_at              TIMESTAMPTZ    NOT NULL,
    occupied_end_at                TIMESTAMPTZ    NOT NULL,

    status                         VARCHAR(30)    NOT NULL
                                                           DEFAULT 'PENDING_CONFIRMATION',

    service_name_snapshot          VARCHAR(150)   NOT NULL,
    duration_minutes_snapshot      INTEGER        NOT NULL,
    buffer_before_minutes_snapshot INTEGER        NOT NULL,
    buffer_after_minutes_snapshot  INTEGER        NOT NULL,
    price_snapshot                 NUMERIC(12, 2) NOT NULL,

    customer_message               TEXT,

    created_at                     TIMESTAMPTZ    NOT NULL DEFAULT now(),
    updated_at                     TIMESTAMPTZ    NOT NULL DEFAULT now(),

    CONSTRAINT ck_appointments_status
        CHECK (status IN (
                          'PENDING_CONFIRMATION',
                          'CONFIRMED',
                          'CANCELLED',
                          'COMPLETED',
                          'NO_SHOW'
            )),

    CONSTRAINT ck_appointments_interval
        CHECK (
            end_at > start_at
                AND occupied_end_at > occupied_start_at
                AND occupied_start_at <= start_at
                AND occupied_end_at >= end_at
            ),

    CONSTRAINT ck_appointments_duration
        CHECK (
            duration_minutes_snapshot BETWEEN 5 AND 1440
                AND buffer_before_minutes_snapshot >= 0
                AND buffer_after_minutes_snapshot >= 0
            ),

    CONSTRAINT ck_appointments_price
        CHECK (price_snapshot >= 0),

    CONSTRAINT fk_appointments_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_appointments_customer
        FOREIGN KEY (tenant_id, customer_id)
            REFERENCES customers (tenant_id, id),

    CONSTRAINT fk_appointments_professional
        FOREIGN KEY (tenant_id, professional_id)
            REFERENCES professionals (tenant_id, id),

    CONSTRAINT fk_appointments_service
        FOREIGN KEY (tenant_id, service_id)
            REFERENCES spa_services (tenant_id, id),

    CONSTRAINT uq_appointments_tenant_id
        UNIQUE (tenant_id, id)
);

ALTER TABLE appointments
    ADD CONSTRAINT ex_appointments_no_overlap EXCLUDE USING gist (
    tenant_id WITH =,
    professional_id WITH =,
    tstzrange(
        occupied_start_at,
        occupied_end_at,
        '[)'
    ) WITH &&
)
WHERE (
    status IN (
        'PENDING_CONFIRMATION',
        'CONFIRMED'
    )
);

CREATE INDEX ix_appointments_tenant_start
    ON appointments (tenant_id, start_at);

CREATE INDEX ix_appointments_tenant_status_start
    ON appointments (tenant_id, status, start_at);

CREATE INDEX ix_appointments_customer
    ON appointments (tenant_id, customer_id);