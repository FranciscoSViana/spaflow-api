CREATE TABLE public_booking_reschedule_idempotency
(

    tenant_id             UUID        NOT NULL,

    booking_id            UUID        NOT NULL,

    idempotency_key       UUID        NOT NULL,

    request_hash          VARCHAR(64) NOT NULL,

    result_start_at       TIMESTAMPTZ NOT NULL,

    result_end_at         TIMESTAMPTZ NOT NULL,

    result_status         VARCHAR(30) NOT NULL,

    result_can_cancel     BOOLEAN     NOT NULL,

    result_can_reschedule BOOLEAN     NOT NULL,

    created_at            TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT pk_public_booking_reschedule_idempotency
        PRIMARY KEY (
                     tenant_id,
                     booking_id,
                     idempotency_key
            ),

    CONSTRAINT fk_public_reschedule_idempotency_booking
        FOREIGN KEY (
                     tenant_id,
                     booking_id
            )
            REFERENCES public_booking_idempotency (
                                                   tenant_id,
                                                   booking_id
                ),

    CONSTRAINT ck_public_reschedule_idempotency_hash
        CHECK (
            request_hash ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_public_reschedule_idempotency_interval
        CHECK (
            result_end_at > result_start_at
        ),

    CONSTRAINT ck_public_reschedule_idempotency_status
        CHECK (
            result_status IN (
                'PENDING_CONFIRMATION',
                'CONFIRMED'
            )
        )
);

CREATE INDEX ix_public_reschedule_idempotency_created_at
    ON public_booking_reschedule_idempotency (
                                              created_at
        );
