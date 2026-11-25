ALTER TABLE otp_notification_outbox
    ADD COLUMN claim_token UUID;

ALTER TABLE otp_notification_outbox
    ADD CONSTRAINT ck_otp_outbox_processing_lock
        CHECK (
            (
                status = 'PROCESSING'
                    AND claim_token IS NOT NULL
                    AND locked_until IS NOT NULL
                )
                OR
            (
                status <> 'PROCESSING'
                    AND claim_token IS NULL
                    AND locked_until IS NULL
                )
            );

CREATE INDEX ix_otp_outbox_processing_recovery
    ON otp_notification_outbox (locked_until) WHERE status = 'PROCESSING';

CREATE INDEX ix_otp_outbox_expiration
    ON otp_notification_outbox (expires_at) WHERE status IN ('PENDING', 'PROCESSING');
