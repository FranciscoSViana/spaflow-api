ALTER TABLE availability_blocks
    ADD COLUMN cancelled_at TIMESTAMPTZ,
    ADD COLUMN cancelled_by UUID;

ALTER TABLE availability_blocks
    ADD CONSTRAINT ck_availability_blocks_cancellation
        CHECK (
            (cancelled_at IS NULL AND cancelled_by IS NULL)
                OR
            (cancelled_at IS NOT NULL AND cancelled_by IS NOT NULL)
            );

CREATE INDEX idx_availability_blocks_active_lookup
    ON availability_blocks (
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at
        ) WHERE cancelled_at IS NULL;
