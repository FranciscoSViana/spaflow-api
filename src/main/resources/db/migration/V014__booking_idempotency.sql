CREATE TABLE booking_idempotency
(
    tenant_id       UUID         NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_hash    CHAR(64)     NOT NULL,
    booking_id      UUID,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_booking_idempotency
        PRIMARY KEY (tenant_id, idempotency_key),

    CONSTRAINT fk_booking_idempotency_booking
        FOREIGN KEY (booking_id)
            REFERENCES appointments (id)
);

CREATE INDEX idx_booking_idempotency_created_at
    ON booking_idempotency (created_at);