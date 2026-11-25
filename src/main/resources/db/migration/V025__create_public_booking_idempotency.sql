CREATE TABLE public_booking_idempotency
(
    tenant_id       UUID        NOT NULL,
    idempotency_key UUID        NOT NULL,
    verification_id UUID        NOT NULL,
    request_hash    VARCHAR(64) NOT NULL,
    booking_id      UUID        NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_public_booking_idempotency
        PRIMARY KEY (tenant_id, idempotency_key),

    CONSTRAINT uk_public_booking_verification
        UNIQUE (tenant_id, verification_id),

    CONSTRAINT uk_public_booking_appointment
        UNIQUE (tenant_id, booking_id),

    CONSTRAINT fk_public_booking_verification
        FOREIGN KEY (tenant_id, verification_id)
            REFERENCES public_customer_verifications (tenant_id, id),

    CONSTRAINT fk_public_booking_appointment
        FOREIGN KEY (tenant_id, booking_id)
            REFERENCES appointments (tenant_id, id),

    CONSTRAINT ck_public_booking_request_hash
        CHECK (request_hash ~ '^[a-f0-9]{64}$'
)
    );

CREATE INDEX ix_public_booking_idempotency_created
    ON public_booking_idempotency (created_at);
