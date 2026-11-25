-- SpaFlow - P01.4.7.3
-- Separação de finalidade das verificações públicas.

ALTER TABLE public_customer_verifications
    ADD COLUMN purpose VARCHAR(30)
        NOT NULL DEFAULT 'BOOKING_CREATION',
    ADD COLUMN booking_id UUID;

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_verification_purpose
        CHECK (
            purpose IN (
                        'BOOKING_CREATION',
                        'BOOKING_MANAGEMENT'
                )
            );

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_verification_purpose_booking
        CHECK (
            (
                purpose = 'BOOKING_CREATION'
                    AND booking_id IS NULL
                )
                OR
            (
                purpose = 'BOOKING_MANAGEMENT'
                    AND booking_id IS NOT NULL
                )
            );

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT fk_public_verification_management_booking
        FOREIGN KEY (tenant_id, booking_id)
            REFERENCES public_booking_idempotency (
                                                   tenant_id,
                                                   booking_id
                );

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_management_no_creation_token
        CHECK (
            purpose <> 'BOOKING_MANAGEMENT'
                OR (
                verification_token_hash IS NULL
                    AND token_expires_at IS NULL
                )
            );

CREATE INDEX ix_public_verification_management_booking
    ON public_customer_verifications (
                                      tenant_id,
                                      booking_id,
                                      expires_at
        ) WHERE purpose = 'BOOKING_MANAGEMENT';

CREATE INDEX ix_public_verification_purpose_expiry
    ON public_customer_verifications (
                                      tenant_id,
                                      purpose,
                                      expires_at
        );
