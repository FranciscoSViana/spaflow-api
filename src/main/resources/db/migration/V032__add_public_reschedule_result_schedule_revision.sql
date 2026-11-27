ALTER TABLE public_booking_reschedule_idempotency
    ADD COLUMN result_schedule_revision BIGINT NOT NULL;

ALTER TABLE public_booking_reschedule_idempotency
    ADD CONSTRAINT ck_public_reschedule_result_revision
        CHECK (result_schedule_revision >= 0);
