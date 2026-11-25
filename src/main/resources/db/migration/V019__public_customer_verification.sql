-- SpaFlow - P01.4.1
-- Verificação pública de e-mail e SMS

CREATE TABLE public_customer_verifications
(
    id                      UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    tenant_id               UUID         NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    full_name               VARCHAR(150) NOT NULL,
    email                   VARCHAR(254) NOT NULL,
    phone                   VARCHAR(20)  NOT NULL,

    email_code_hash         VARCHAR(255) NOT NULL,
    sms_code_hash           VARCHAR(255) NOT NULL,

    email_verified_at       TIMESTAMPTZ,
    sms_verified_at         TIMESTAMPTZ,

    attempts                INTEGER      NOT NULL DEFAULT 0,
    resend_count            INTEGER      NOT NULL DEFAULT 0,

    expires_at              TIMESTAMPTZ  NOT NULL,
    last_sent_at            TIMESTAMPTZ  NOT NULL DEFAULT now(),

    verification_token_hash CHAR(64),
    token_expires_at        TIMESTAMPTZ,
    consumed_at             TIMESTAMPTZ,

    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uq_public_verification_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_public_verification_attempts
        CHECK (attempts BETWEEN 0 AND 5),

    CONSTRAINT ck_public_verification_resends
        CHECK (resend_count BETWEEN 0 AND 3),

    CONSTRAINT ck_public_verification_name
        CHECK (length(trim(full_name)) > 0),

    CONSTRAINT ck_public_verification_expiry
        CHECK (expires_at > created_at),

    CONSTRAINT ck_public_verification_token_expiry
        CHECK (
            verification_token_hash IS NULL
                OR token_expires_at IS NOT NULL
            )
);

CREATE UNIQUE INDEX uq_public_verification_token
    ON public_customer_verifications (verification_token_hash) WHERE verification_token_hash IS NOT NULL;

CREATE INDEX ix_public_verification_tenant_expiry
    ON public_customer_verifications (tenant_id, expires_at);

CREATE INDEX ix_public_verification_cleanup
    ON public_customer_verifications (expires_at);

CREATE INDEX ix_public_verification_token_expiry
    ON public_customer_verifications (token_expires_at) WHERE verification_token_hash IS NOT NULL
      AND consumed_at IS NULL;
