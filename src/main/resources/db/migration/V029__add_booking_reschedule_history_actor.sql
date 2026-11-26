ALTER TABLE appointment_reschedule_history
    ADD COLUMN actor_type VARCHAR(30),
    ADD COLUMN actor_customer_id UUID;

UPDATE appointment_reschedule_history
SET actor_type = CASE
                     WHEN changed_by IS NOT NULL THEN 'ADMIN_USER'
                     ELSE 'LEGACY_UNSPECIFIED'
    END;

ALTER TABLE appointment_reschedule_history
    ALTER COLUMN actor_type SET NOT NULL;

ALTER TABLE appointment_reschedule_history
    ADD CONSTRAINT ck_reschedule_history_actor
        CHECK (
            (
                actor_type = 'ADMIN_USER'
                    AND changed_by IS NOT NULL
                    AND actor_customer_id IS NULL
                )
                OR
            (
                actor_type = 'PUBLIC_CUSTOMER'
                    AND changed_by IS NULL
                    AND actor_customer_id IS NOT NULL
                )
                OR
            (
                actor_type IN (
                               'SYSTEM',
                               'LEGACY_UNSPECIFIED'
                    )
                    AND changed_by IS NULL
                    AND actor_customer_id IS NULL
                )
            );

ALTER TABLE appointment_reschedule_history
    ADD CONSTRAINT fk_reschedule_history_actor_customer
        FOREIGN KEY (tenant_id, actor_customer_id)
            REFERENCES customers (tenant_id, id);

CREATE INDEX ix_reschedule_history_actor_customer
    ON appointment_reschedule_history (
                                       tenant_id,
                                       actor_customer_id
        ) WHERE actor_customer_id IS NOT NULL;