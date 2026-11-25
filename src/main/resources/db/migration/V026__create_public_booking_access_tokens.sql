CREATE TABLE public_booking_access_tokens
(
    id         UUID PRIMARY KEY,

    tenant_id  UUID        NOT NULL,

    booking_id UUID        NOT NULL,

    token_hash VARCHAR(64) NOT NULL,

    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    expires_at TIMESTAMPTZ NOT NULL,

    revoked_at TIMESTAMPTZ,

    CONSTRAINT fk_public_booking_access_booking
        FOREIGN KEY (tenant_id, booking_id)
            REFERENCES public_booking_idempotency (
                                                   tenant_id,
                                                   booking_id
                ),

    CONSTRAINT uk_public_booking_access_token_hash
        UNIQUE (token_hash),

    CONSTRAINT ck_public_booking_access_token_hash
        CHECK (
            token_hash ~ '^[a-f0-9]{64}$'
) ,

    CONSTRAINT ck_public_booking_access_expiration
        CHECK (
            expires_at > created_at
        ),

    CONSTRAINT ck_public_booking_access_revocation
        CHECK (
            revoked_at IS NULL
            OR revoked_at >= created_at
        )
);

CREATE INDEX ix_public_booking_access_booking
    ON public_booking_access_tokens (
                                     tenant_id,
                                     booking_id
        );

CREATE INDEX ix_public_booking_access_expiration
    ON public_booking_access_tokens (
                                     expires_at
        );
