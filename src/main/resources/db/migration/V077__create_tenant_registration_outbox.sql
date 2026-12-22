-- SPAFLOW - F9.1.B
-- Outbox de notificacoes do cadastro de estabelecimentos.

CREATE TABLE public.tenant_registration_outbox
(
    id                UUID PRIMARY KEY,

    verification_id   UUID        NOT NULL
        REFERENCES public.tenant_registration_verifications (id)
            ON DELETE RESTRICT,

    encrypted_payload TEXT,

    key_version       VARCHAR(32),

    status            VARCHAR(20) NOT NULL
        DEFAULT 'PENDING',

    attempts          INTEGER     NOT NULL
        DEFAULT 0,

    created_at        TIMESTAMPTZ NOT NULL
        DEFAULT clock_timestamp(),

    next_attempt_at   TIMESTAMPTZ NOT NULL
        DEFAULT clock_timestamp(),

    lease_id          UUID,

    lease_until       TIMESTAMPTZ,

    sent_at           TIMESTAMPTZ,

    CONSTRAINT uk_registration_outbox_verification
        UNIQUE (verification_id),

    CONSTRAINT ck_registration_outbox_status
        CHECK (
            status IN (
                       'PENDING',
                       'PROCESSING',
                       'SENT',
                       'FAILED',
                       'CANCELLED'
                )
            ),

    CONSTRAINT ck_registration_outbox_attempts
        CHECK (
            attempts BETWEEN 0 AND 5
            ),

    CONSTRAINT ck_registration_outbox_payload
        CHECK (
            (
                status IN ('PENDING', 'PROCESSING')
                    AND encrypted_payload IS NOT NULL
                    AND length(encrypted_payload)
                    BETWEEN 1 AND 65536
                    AND key_version IS NOT NULL
                    AND length(trim(key_version)) > 0
                )
                OR
            (
                status IN ('SENT', 'FAILED', 'CANCELLED')
                    AND encrypted_payload IS NULL
                    AND key_version IS NULL
                )
            ),

    CONSTRAINT ck_registration_outbox_lease
        CHECK (
            (
                status = 'PROCESSING'
                    AND lease_id IS NOT NULL
                    AND lease_until IS NOT NULL
                    AND attempts >= 1
                )
                OR
            (
                status <> 'PROCESSING'
                    AND lease_id IS NULL
                    AND lease_until IS NULL
                )
            ),

    CONSTRAINT ck_registration_outbox_sent
        CHECK (
            (
                status = 'SENT'
                    AND sent_at IS NOT NULL
                )
                OR
            (
                status <> 'SENT'
                    AND sent_at IS NULL
                )
            )
);

CREATE INDEX ix_registration_outbox_pending
    ON public.tenant_registration_outbox (
                                          next_attempt_at,
                                          created_at
        ) WHERE status = 'PENDING';


CREATE INDEX ix_registration_outbox_processing
    ON public.tenant_registration_outbox (
                                          lease_until
        ) WHERE status = 'PROCESSING';


REVOKE ALL
    ON public.tenant_registration_outbox
    FROM PUBLIC;


DO
$permissions$
BEGIN

    IF
EXISTS (
        SELECT 1
        FROM pg_catalog.pg_roles
        WHERE rolname = 'spaflow_app'
    ) THEN

        REVOKE ALL

            ON public.tenant_registration_outbox

            FROM spaflow_app;


GRANT SELECT, INSERT
    ON public.tenant_registration_outbox
    TO spaflow_app;


GRANT UPDATE (
              encrypted_payload,
              key_version,
              status,
              attempts,
              next_attempt_at,
              lease_id,
              lease_until,
              sent_at
    )
    ON public.tenant_registration_outbox
    TO spaflow_app;

END IF;

END;
$permissions$;