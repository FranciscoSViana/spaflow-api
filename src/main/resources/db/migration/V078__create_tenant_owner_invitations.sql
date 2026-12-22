CREATE TABLE public.tenant_owner_invitations
(
    registration_id   UUID PRIMARY KEY
        REFERENCES public.tenant_registration_requests (id)
            ON DELETE RESTRICT,

    token_hash        CHAR(64)    NOT NULL UNIQUE,

    issued_at         TIMESTAMPTZ NOT NULL,
    expires_at        TIMESTAMPTZ NOT NULL,

    activated_at      TIMESTAMPTZ,

    activated_user_id UUID
        REFERENCES public.users (id)
            ON DELETE RESTRICT,

    message_id        UUID        NOT NULL UNIQUE,

    encrypted_payload TEXT,
    key_version       VARCHAR(32),

    delivery_status   VARCHAR(20) NOT NULL
                                           DEFAULT 'PENDING',

    attempts          INTEGER     NOT NULL DEFAULT 0,

    next_attempt_at   TIMESTAMPTZ NOT NULL
                                           DEFAULT now(),

    lease_id          UUID,
    lease_until       TIMESTAMPTZ,

    CONSTRAINT ck_owner_invitation_hash
        CHECK (token_hash ~ '^[0-9a-f]{64}$'
) ,

    CONSTRAINT ck_owner_invitation_dates
        CHECK (
            expires_at > issued_at
            AND (
                activated_at IS NULL
                OR (
                    activated_at >= issued_at
                    AND activated_at < expires_at
                )
            )
        ),

    CONSTRAINT ck_owner_invitation_activation
        CHECK (
            (activated_at IS NULL)
            =
            (activated_user_id IS NULL)
        ),

    CONSTRAINT ck_owner_invitation_status
        CHECK (
            delivery_status IN (
                'PENDING',
                'PROCESSING',
                'SENT',
                'FAILED',
                'CANCELLED'
            )
        ),

    CONSTRAINT ck_owner_invitation_attempts
        CHECK (attempts BETWEEN 0 AND 5),

    CONSTRAINT ck_owner_invitation_payload
        CHECK (
            (
                delivery_status IN ('PENDING', 'PROCESSING')
                AND encrypted_payload IS NOT NULL
                AND key_version IS NOT NULL
            )
            OR
            (
                delivery_status IN ('SENT', 'FAILED', 'CANCELLED')
                AND encrypted_payload IS NULL
                AND key_version IS NULL
            )
        ),

    CONSTRAINT ck_owner_invitation_lease
        CHECK (
            (
                delivery_status = 'PROCESSING'
                AND lease_id IS NOT NULL
                AND lease_until IS NOT NULL
            )
            OR
            (
                delivery_status <> 'PROCESSING'
                AND lease_id IS NULL
                AND lease_until IS NULL
            )
        ),

    CONSTRAINT ck_owner_invitation_activated_delivery
        CHECK (
            activated_at IS NULL
            OR delivery_status IN ('SENT', 'CANCELLED')
        )
);

CREATE INDEX ix_owner_invitation_delivery
    ON public.tenant_owner_invitations (next_attempt_at) WHERE delivery_status IN ('PENDING', 'PROCESSING');

CREATE INDEX ix_owner_invitation_user
    ON public.tenant_owner_invitations (activated_user_id) WHERE activated_user_id IS NOT NULL;

DO
$$
BEGIN
    IF
EXISTS (
        SELECT 1
        FROM pg_roles
        WHERE rolname = 'spaflow_app'
    ) THEN

        GRANT
SELECT,
INSERT
ON public.tenant_owner_invitations
    TO spaflow_app;

GRANT UPDATE (
              token_hash,
              issued_at,
              expires_at,
              activated_at,
              activated_user_id,
              message_id,
              encrypted_payload,
              key_version,
              delivery_status,
              attempts,
              next_attempt_at,
              lease_id,
              lease_until
    )
    ON public.tenant_owner_invitations
    TO spaflow_app;

END IF;
END;
$$;
