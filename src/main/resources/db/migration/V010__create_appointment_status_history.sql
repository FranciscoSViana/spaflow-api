CREATE TABLE appointment_status_history
(
    id              UUID PRIMARY KEY,
    tenant_id       UUID        NOT NULL,
    appointment_id  UUID        NOT NULL,

    previous_status VARCHAR(30),
    new_status      VARCHAR(30) NOT NULL,

    changed_by      UUID,
    reason          VARCHAR(500),

    changed_at      TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT fk_appointment_history_appointment
        FOREIGN KEY (tenant_id, appointment_id)
            REFERENCES appointments (tenant_id, id),

    CONSTRAINT ck_appointment_history_previous_status
        CHECK (
            previous_status IS NULL
                OR previous_status IN (
                                       'PENDING_CONFIRMATION',
                                       'CONFIRMED',
                                       'CANCELLED',
                                       'COMPLETED',
                                       'NO_SHOW'
                )
            ),

    CONSTRAINT ck_appointment_history_new_status
        CHECK (
            new_status IN (
                           'PENDING_CONFIRMATION',
                           'CONFIRMED',
                           'CANCELLED',
                           'COMPLETED',
                           'NO_SHOW'
                )
            ),

    CONSTRAINT ck_appointment_history_status_changed
        CHECK (
            previous_status IS NULL
                OR previous_status <> new_status
            )
);

CREATE INDEX ix_appointment_history_booking
    ON appointment_status_history (
                                   tenant_id,
                                   appointment_id,
                                   changed_at,
                                   id
        );

CREATE INDEX ix_appointment_history_changed_by
    ON appointment_status_history (
                                   tenant_id,
                                   changed_by
        );