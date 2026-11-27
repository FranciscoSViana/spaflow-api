ALTER TABLE appointments
    ADD COLUMN schedule_revision BIGINT NOT NULL DEFAULT 0;

UPDATE appointments a
SET schedule_revision = (SELECT COUNT(*)
                         FROM appointment_reschedule_history h
                         WHERE h.tenant_id = a.tenant_id
                           AND h.appointment_id = a.id);

ALTER TABLE appointments
    ADD CONSTRAINT ck_appointments_schedule_revision
        CHECK (schedule_revision >= 0);
