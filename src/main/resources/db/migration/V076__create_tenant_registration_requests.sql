-- ==========================================================
-- SPAFLOW - F9.1.A
-- CADASTRO DE ESTABELECIMENTOS
-- PostgreSQL 17
-- ==========================================================


-- ==========================================================
-- 1. SOLICITACOES DE CADASTRO
-- ==========================================================

CREATE TABLE public.tenant_registration_requests
(
    id                  UUID PRIMARY KEY
        DEFAULT gen_random_uuid(),

    idempotency_key     UUID         NOT NULL,

    establishment_name  VARCHAR(150) NOT NULL,

    requested_slug      VARCHAR(100) NOT NULL,

    segment             VARCHAR(40)  NOT NULL,

    owner_full_name     VARCHAR(150) NOT NULL,

    owner_email         VARCHAR(254) NOT NULL,

    phone               VARCHAR(20)  NOT NULL,

    commercial_phone    VARCHAR(20),

    postal_code         VARCHAR(8),

    city                VARCHAR(100) NOT NULL,

    state               CHAR(2)      NOT NULL,

    address_line        VARCHAR(250),

    address_number      VARCHAR(30),

    address_complement  VARCHAR(150),

    neighborhood        VARCHAR(100),

    description         VARCHAR(2000),

    website_url         VARCHAR(2048),

    instagram_url       VARCHAR(2048),

    timezone            VARCHAR(60)  NOT NULL
        DEFAULT 'America/Sao_Paulo',

    terms_version       VARCHAR(40)  NOT NULL,

    terms_accepted_at   TIMESTAMPTZ  NOT NULL
        DEFAULT now(),

    status              VARCHAR(30)  NOT NULL
        DEFAULT 'PENDING_EMAIL_VERIFICATION',

    email_verified_at   TIMESTAMPTZ,

    reviewed_by_user_id UUID
        REFERENCES public.users (id)
            ON DELETE RESTRICT,

    reviewed_at         TIMESTAMPTZ,

    rejection_reason    VARCHAR(1000),

    approved_tenant_id  UUID
        REFERENCES public.tenants (id)
            ON DELETE RESTRICT,

    created_at          TIMESTAMPTZ  NOT NULL
        DEFAULT now(),

    updated_at          TIMESTAMPTZ  NOT NULL
        DEFAULT now(),


    -- ======================================================
    -- UNICIDADE
    -- ======================================================

    CONSTRAINT uk_tenant_registration_idempotency
        UNIQUE (idempotency_key),

    CONSTRAINT uk_tenant_registration_approved_tenant
        UNIQUE (approved_tenant_id),


    -- ======================================================
    -- VALIDACAO DOS DADOS
    -- ======================================================

    CONSTRAINT ck_tenant_registration_name
        CHECK (
            length(trim(establishment_name)) > 0
            ),

    CONSTRAINT ck_tenant_registration_owner_name
        CHECK (
            length(trim(owner_full_name)) > 0
            ),

    CONSTRAINT ck_tenant_registration_email
        CHECK (
            owner_email = lower(trim(owner_email))
                AND owner_email ~
            '^[^[:space:]@]+@[^[:space:]@]+[.][^[:space:]@]+$'
) ,

    CONSTRAINT ck_tenant_registration_phone
        CHECK (
            phone ~ '^[+][1-9][0-9]{7,14}$'
        ),

    CONSTRAINT ck_tenant_registration_commercial_phone
        CHECK (
            commercial_phone IS NULL
            OR commercial_phone ~ '^[+][1-9][0-9]{7,14}$'
        ),

    CONSTRAINT ck_tenant_registration_timezone
        CHECK (
            length(trim(timezone)) > 0
        ),

    CONSTRAINT ck_tenant_registration_slug
        CHECK (
            requested_slug ~ '^[a-z0-9]+(-[a-z0-9]+)*$'
        ),

    CONSTRAINT ck_tenant_registration_segment
        CHECK (
            segment IN (
                'SPA',
                'AESTHETIC_CLINIC',
                'WELLNESS_CENTER',
                'MASSAGE_THERAPY',
                'BEAUTY_SALON',
                'BARBERSHOP',
                'INDEPENDENT_PROFESSIONAL',
                'OTHER'
            )
        ),

    CONSTRAINT ck_tenant_registration_postal_code
        CHECK (
            postal_code IS NULL
            OR postal_code ~ '^[0-9]{8}$'
        ),

    CONSTRAINT ck_tenant_registration_city
        CHECK (
            length(trim(city)) > 0
        ),

    CONSTRAINT ck_tenant_registration_state
        CHECK (
            state IN (
                'AC', 'AL', 'AP', 'AM', 'BA', 'CE',
                'DF', 'ES', 'GO', 'MA', 'MT', 'MS',
                'MG', 'PA', 'PB', 'PR', 'PE', 'PI',
                'RJ', 'RN', 'RS', 'RO', 'RR', 'SC',
                'SP', 'SE', 'TO'
            )
        ),

    CONSTRAINT ck_tenant_registration_terms
        CHECK (
            length(trim(terms_version)) > 0
        ),


    -- ======================================================
    -- STATUS
    -- ======================================================

    CONSTRAINT ck_tenant_registration_status
        CHECK (
            status IN (
                'PENDING_EMAIL_VERIFICATION',
                'PENDING_REVIEW',
                'APPROVED',
                'REJECTED',
                'CANCELLED'
            )
        ),


    -- ======================================================
    -- CONSISTENCIA DO PROCESSO DE ANALISE
    -- ======================================================

    CONSTRAINT ck_tenant_registration_review_state
        CHECK (

            (
                status = 'PENDING_EMAIL_VERIFICATION'
                AND email_verified_at IS NULL
                AND reviewed_by_user_id IS NULL
                AND reviewed_at IS NULL
                AND approved_tenant_id IS NULL
                AND rejection_reason IS NULL
            )

            OR

            (
                status = 'PENDING_REVIEW'
                AND email_verified_at IS NOT NULL
                AND reviewed_by_user_id IS NULL
                AND reviewed_at IS NULL
                AND approved_tenant_id IS NULL
                AND rejection_reason IS NULL
            )

            OR

            (
                status = 'APPROVED'
                AND email_verified_at IS NOT NULL
                AND reviewed_by_user_id IS NOT NULL
                AND reviewed_at IS NOT NULL
                AND approved_tenant_id IS NOT NULL
                AND rejection_reason IS NULL
            )

            OR

            (
                status = 'REJECTED'
                AND email_verified_at IS NOT NULL
                AND reviewed_by_user_id IS NOT NULL
                AND reviewed_at IS NOT NULL
                AND approved_tenant_id IS NULL
                AND rejection_reason IS NOT NULL
                AND length(trim(rejection_reason)) > 0
            )

            OR

            (
                status = 'CANCELLED'
                AND reviewed_by_user_id IS NULL
                AND reviewed_at IS NULL
                AND approved_tenant_id IS NULL
                AND rejection_reason IS NULL
            )
        ),


    -- ======================================================
    -- CONSISTENCIA TEMPORAL
    -- ======================================================

    CONSTRAINT ck_tenant_registration_dates
        CHECK (

            updated_at >= created_at

            AND terms_accepted_at <= created_at

            AND (
                email_verified_at IS NULL
                OR email_verified_at BETWEEN
                    created_at AND updated_at
            )

            AND (
                reviewed_at IS NULL
                OR (
                    email_verified_at IS NOT NULL
                    AND reviewed_at BETWEEN
                        email_verified_at AND updated_at
                )
            )
        )
);


-- ==========================================================
-- 2. INDICES DAS SOLICITACOES
-- ==========================================================

CREATE INDEX ix_tenant_registration_status_created
    ON public.tenant_registration_requests (
                                            status,
                                            created_at DESC
        );


CREATE INDEX ix_tenant_registration_owner_email
    ON public.tenant_registration_requests (
                                            owner_email
        );


CREATE INDEX ix_tenant_registration_requested_slug
    ON public.tenant_registration_requests (
                                            requested_slug
        );


CREATE INDEX ix_tenant_registration_reviewer
    ON public.tenant_registration_requests (
                                            reviewed_by_user_id
        );


-- ==========================================================
-- 3. VERIFICACOES DE E-MAIL
-- ==========================================================

CREATE TABLE public.tenant_registration_verifications
(
    id              UUID PRIMARY KEY
        DEFAULT gen_random_uuid(),

    registration_id UUID        NOT NULL
        REFERENCES public.tenant_registration_requests (id)
            ON DELETE RESTRICT,

    token_hash      VARCHAR(64) NOT NULL,

    created_at      TIMESTAMPTZ NOT NULL
        DEFAULT now(),

    expires_at      TIMESTAMPTZ NOT NULL,

    consumed_at     TIMESTAMPTZ,

    revoked_at      TIMESTAMPTZ,


    CONSTRAINT uk_tenant_registration_token_hash
        UNIQUE (token_hash),


    CONSTRAINT ck_tenant_registration_token_hash
        CHECK (
            token_hash ~ '^[a-f0-9]{64}$'
) ,


    CONSTRAINT ck_tenant_registration_token_expiration
        CHECK (
            expires_at > created_at
        ),


    CONSTRAINT ck_tenant_registration_token_consumption
        CHECK (
            consumed_at IS NULL
            OR (
                consumed_at >= created_at
                AND consumed_at < expires_at
            )
        ),


    CONSTRAINT ck_tenant_registration_token_revocation
        CHECK (
            revoked_at IS NULL
            OR revoked_at >= created_at
        ),


    CONSTRAINT ck_tenant_registration_token_final_state
        CHECK (
            consumed_at IS NULL
            OR revoked_at IS NULL
        )
);


-- Somente uma verificacao aberta por solicitacao.

CREATE UNIQUE INDEX ux_tenant_registration_open_verification
    ON public.tenant_registration_verifications (
                                                 registration_id
        ) WHERE consumed_at IS NULL
      AND revoked_at IS NULL;


-- Somente uma verificacao consumida por solicitacao.

CREATE UNIQUE INDEX ux_tenant_registration_consumed_verification
    ON public.tenant_registration_verifications (
                                                 registration_id
        ) WHERE consumed_at IS NOT NULL;


CREATE INDEX ix_tenant_registration_verification_expiration
    ON public.tenant_registration_verifications (
                                                 expires_at
        );


-- ==========================================================
-- 4. HISTORICO DAS SOLICITACOES
-- ==========================================================

CREATE TABLE public.tenant_registration_history
(
    id              UUID PRIMARY KEY
        DEFAULT gen_random_uuid(),

    registration_id UUID        NOT NULL
        REFERENCES public.tenant_registration_requests (id)
            ON DELETE RESTRICT,

    previous_status VARCHAR(30),

    new_status      VARCHAR(30) NOT NULL,

    actor_user_id   UUID
        REFERENCES public.users (id)
            ON DELETE RESTRICT,

    event_type      VARCHAR(30) NOT NULL,

    created_at      TIMESTAMPTZ NOT NULL
        DEFAULT now(),


    CONSTRAINT ck_tenant_registration_history_previous
        CHECK (
            previous_status IS NULL
                OR previous_status IN (
                                       'PENDING_EMAIL_VERIFICATION',
                                       'PENDING_REVIEW',
                                       'APPROVED',
                                       'REJECTED',
                                       'CANCELLED'
                )
            ),


    CONSTRAINT ck_tenant_registration_history_new
        CHECK (
            new_status IN (
                           'PENDING_EMAIL_VERIFICATION',
                           'PENDING_REVIEW',
                           'APPROVED',
                           'REJECTED',
                           'CANCELLED'
                )
            ),


    CONSTRAINT ck_tenant_registration_history_event
        CHECK (
            event_type IN (
                           'CREATED',
                           'STATUS_CHANGED'
                )
            ),


    CONSTRAINT ck_tenant_registration_history_transition
        CHECK (

            CASE event_type

                WHEN 'CREATED' THEN
                    previous_status IS NULL
                        AND new_status =
                            'PENDING_EMAIL_VERIFICATION'

                WHEN 'STATUS_CHANGED' THEN
                    previous_status IS NOT NULL
                        AND (
                        (
                            previous_status =
                            'PENDING_EMAIL_VERIFICATION'
                                AND new_status IN (
                                                   'PENDING_REVIEW',
                                                   'CANCELLED'
                                )
                            )
                            OR
                        (
                            previous_status = 'PENDING_REVIEW'
                                AND new_status IN (
                                                   'APPROVED',
                                                   'REJECTED',
                                                   'CANCELLED'
                                )
                            )
                        )

                ELSE FALSE
                END
            ),


    CONSTRAINT ck_tenant_registration_history_actor
        CHECK (
            new_status NOT IN (
                               'APPROVED',
                               'REJECTED'
                )
                OR actor_user_id IS NOT NULL
            )
);


CREATE INDEX ix_tenant_registration_history_registration
    ON public.tenant_registration_history (
                                           registration_id,
                                           created_at
        );


-- ==========================================================
-- 5. PROTECAO DO CICLO DE VIDA DAS VERIFICACOES
-- ==========================================================

CREATE FUNCTION public.enforce_tenant_registration_verification()
    RETURNS TRIGGER

    LANGUAGE plpgsql

SET search_path = pg_catalog, pg_temp

AS $function$
BEGIN

    IF
TG_OP = 'INSERT' THEN

        IF NEW.consumed_at IS NOT NULL
            OR NEW.revoked_at IS NOT NULL THEN

            RAISE EXCEPTION
                'Estado inicial da verificacao invalido.'
                USING ERRCODE = '23514';

END IF;


        IF
NOT EXISTS (

            SELECT 1
            FROM public.tenant_registration_requests r
            WHERE r.id = NEW.registration_id
              AND r.status =
                  'PENDING_EMAIL_VERIFICATION'

        ) THEN

            RAISE EXCEPTION
                'Solicitacao indisponivel para verificacao.'
                USING ERRCODE = '23514';

END IF;

RETURN NEW;

END IF;


    -- Tokens consumidos ou revogados sao finais.

    IF
OLD.consumed_at IS NOT NULL
        OR OLD.revoked_at IS NOT NULL THEN

        RAISE EXCEPTION
            'Verificacao ja finalizada.'
            USING ERRCODE = '23514';

END IF;


    -- Somente consumo ou revogacao podem ser alterados.

    IF
(

        to_jsonb(NEW) - ARRAY[
            'consumed_at',
            'revoked_at'
        ]::TEXT[]

    ) IS DISTINCT FROM (

        to_jsonb(OLD) - ARRAY[
            'consumed_at',
            'revoked_at'
        ]::TEXT[]

    ) THEN

        RAISE EXCEPTION
            'Dados originais da verificacao sao imutaveis.'
            USING ERRCODE = '23514';

END IF;


    IF
NEW.consumed_at IS NOT NULL THEN

        IF OLD.expires_at <= clock_timestamp()
            OR NEW.consumed_at > clock_timestamp() THEN

            RAISE EXCEPTION
                'Verificacao expirada ou data de consumo invalida.'
                USING ERRCODE = '23514';

END IF;


        IF
NOT EXISTS (

            SELECT 1
            FROM public.tenant_registration_requests r
            WHERE r.id = NEW.registration_id
              AND r.status =
                  'PENDING_EMAIL_VERIFICATION'

        ) THEN

            RAISE EXCEPTION
                'Solicitacao indisponivel para verificacao.'
                USING ERRCODE = '23514';

END IF;

END IF;

RETURN NEW;

END;
$function$;


CREATE TRIGGER trg_tenant_registration_verification

    BEFORE INSERT OR
UPDATE
    ON public.tenant_registration_verifications
    FOR EACH ROW
    EXECUTE FUNCTION
    public.enforce_tenant_registration_verification();


-- ==========================================================
-- 6. PROTECAO DAS TRANSICOES DE STATUS
-- ==========================================================

CREATE FUNCTION public.enforce_tenant_registration_transition()
    RETURNS TRIGGER

    LANGUAGE plpgsql

SET search_path = pg_catalog, pg_temp

AS $function$
BEGIN

    -- Toda solicitacao deve iniciar com e-mail pendente.

    IF
TG_OP = 'INSERT' THEN

        IF NEW.status <>
            'PENDING_EMAIL_VERIFICATION' THEN

            RAISE EXCEPTION
                'Status inicial da solicitacao invalido.'
                USING ERRCODE = '23514';

END IF;

RETURN NEW;

END IF;


    -- Solicitacoes finalizadas nao podem ser reabertas.

    IF
OLD.status IN (
        'APPROVED',
        'REJECTED',
        'CANCELLED'
    ) THEN

        RAISE EXCEPTION
            'Solicitacao ja finalizada.'
            USING ERRCODE = '23514';

END IF;


    -- Os dados enviados originalmente sao imutaveis.

    IF
(

        to_jsonb(NEW) - ARRAY[
            'status',
            'email_verified_at',
            'reviewed_by_user_id',
            'reviewed_at',
            'rejection_reason',
            'approved_tenant_id',
            'updated_at'
        ]::TEXT[]

    ) IS DISTINCT FROM (

        to_jsonb(OLD) - ARRAY[
            'status',
            'email_verified_at',
            'reviewed_by_user_id',
            'reviewed_at',
            'rejection_reason',
            'approved_tenant_id',
            'updated_at'
        ]::TEXT[]

    ) THEN

        RAISE EXCEPTION
            'Dados originais da solicitacao sao imutaveis.'
            USING ERRCODE = '23514';

END IF;


    IF
OLD.status =
        'PENDING_EMAIL_VERIFICATION' THEN

        IF NEW.status NOT IN (
            'PENDING_REVIEW',
            'CANCELLED'
        ) THEN

            RAISE EXCEPTION
                'E-mail deve ser verificado antes da analise.'
                USING ERRCODE = '23514';

END IF;


        IF
NEW.status = 'PENDING_REVIEW' THEN

            IF NOT EXISTS (

                SELECT 1
                FROM public.tenant_registration_verifications v
                WHERE v.registration_id = OLD.id
                  AND v.consumed_at =
                      NEW.email_verified_at
                  AND v.revoked_at IS NULL

            ) THEN

                RAISE EXCEPTION
                    'Verificacao valida nao encontrada.'
                    USING ERRCODE = '23514';

END IF;

        ELSIF
NEW.email_verified_at IS NOT NULL THEN

            RAISE EXCEPTION
                'Cancelamento nao pode verificar o e-mail.'
                USING ERRCODE = '23514';

END IF;


    ELSIF
OLD.status = 'PENDING_REVIEW' THEN

        IF NEW.status NOT IN (
            'APPROVED',
            'REJECTED',
            'CANCELLED'
        ) THEN

            RAISE EXCEPTION
                'Transicao de status invalida.'
                USING ERRCODE = '23514';

END IF;


        IF
NEW.email_verified_at
            IS DISTINCT FROM
                OLD.email_verified_at THEN

            RAISE EXCEPTION
                'Data de verificacao nao pode ser alterada.'
                USING ERRCODE = '23514';

END IF;

END IF;


    NEW.updated_at
:= clock_timestamp();

RETURN NEW;

END;
$function$;


CREATE TRIGGER trg_tenant_registration_transition

    BEFORE INSERT OR
UPDATE
    ON public.tenant_registration_requests
    FOR EACH ROW
    EXECUTE FUNCTION
    public.enforce_tenant_registration_transition();


-- ==========================================================
-- 7. HISTORICO AUTOMATICO
-- ==========================================================

CREATE FUNCTION public.record_tenant_registration_history()
    RETURNS TRIGGER

    LANGUAGE plpgsql

SECURITY DEFINER

SET search_path = pg_catalog, pg_temp

AS $function$
BEGIN

    IF
TG_OP = 'INSERT' THEN

        INSERT INTO public.tenant_registration_history
        (
            registration_id,
            previous_status,
            new_status,
            actor_user_id,
            event_type
        )
        VALUES
        (
            NEW.id,
            NULL,
            NEW.status,
            NULL,
            'CREATED'
        );


    ELSIF
OLD.status IS DISTINCT FROM NEW.status THEN

        INSERT INTO public.tenant_registration_history
        (
            registration_id,
            previous_status,
            new_status,
            actor_user_id,
            event_type
        )
        VALUES
        (
            NEW.id,
            OLD.status,
            NEW.status,
            NEW.reviewed_by_user_id,
            'STATUS_CHANGED'
        );

END IF;

RETURN NEW;

END;
$function$;


CREATE TRIGGER trg_tenant_registration_history

    AFTER INSERT OR
UPDATE OF status

ON public.tenant_registration_requests
    FOR EACH ROW
    EXECUTE FUNCTION
    public.record_tenant_registration_history();


REVOKE ALL
    ON FUNCTION
    public.record_tenant_registration_history()
    FROM PUBLIC;


-- ==========================================================
-- 8. PRIVILEGIOS POSTGRESQL
-- ==========================================================

REVOKE ALL
    ON public.tenant_registration_requests,
    public.tenant_registration_verifications,
    public.tenant_registration_history
    FROM PUBLIC;


DO
$permissions$
BEGIN

    -- A role spaflow_app existe no ambiente de producao.
    -- Sua existencia nao e obrigatoria nos ambientes locais.

    IF
EXISTS (

        SELECT 1
        FROM pg_catalog.pg_roles
        WHERE rolname = 'spaflow_app'

    ) THEN

        REVOKE ALL

            ON public.tenant_registration_requests,
               public.tenant_registration_verifications,
               public.tenant_registration_history

            FROM spaflow_app;


GRANT SELECT, INSERT
    ON public.tenant_registration_requests
    TO spaflow_app;


GRANT UPDATE (
              status,
              email_verified_at,
              reviewed_by_user_id,
              reviewed_at,
              rejection_reason,
              approved_tenant_id
    )
    ON public.tenant_registration_requests
    TO spaflow_app;


GRANT SELECT, INSERT
    ON public.tenant_registration_verifications
    TO spaflow_app;


GRANT UPDATE (
              consumed_at,
              revoked_at
    )
    ON public.tenant_registration_verifications
    TO spaflow_app;


GRANT SELECT
    ON public.tenant_registration_history
    TO spaflow_app;

END IF;

END;
$permissions$;
