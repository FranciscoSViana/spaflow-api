CREATE TABLE appointment_reschedule_history
(
    id                UUID PRIMARY KEY,

    tenant_id         UUID        NOT NULL,
    appointment_id    UUID        NOT NULL,

    previous_start_at TIMESTAMPTZ NOT NULL,
    previous_end_at   TIMESTAMPTZ NOT NULL,

    new_start_at      TIMESTAMPTZ NOT NULL,
    new_end_at        TIMESTAMPTZ NOT NULL,

    changed_by        UUID,
    reason            VARCHAR(500),

    changed_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_reschedule_appointment
        FOREIGN KEY (tenant_id, appointment_id)
            REFERENCES appointments (tenant_id, id),

    CONSTRAINT ck_reschedule_previous_interval
        CHECK (previous_end_at > previous_start_at),

    CONSTRAINT ck_reschedule_new_interval
        CHECK (new_end_at > new_start_at),

    CONSTRAINT ck_reschedule_changed_start
        CHECK (previous_start_at <> new_start_at)
);

CREATE INDEX idx_reschedule_history_appointment
    ON appointment_reschedule_history (
                                       tenant_id,
                                       appointment_id,
                                       changed_at,
                                       id
        );