CREATE TABLE public.website_sites
(
    site_key          VARCHAR(36) PRIMARY KEY,

    tenant_id         UUID UNIQUE
        REFERENCES public.tenants (id)
            ON DELETE RESTRICT,

    revision          BIGINT      NOT NULL DEFAULT 0,

    draft_version     INTEGER,

    published_version INTEGER,

    published_at      TIMESTAMPTZ,

    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),

    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),

    CONSTRAINT ck_website_site_scope
        CHECK (
            site_key = COALESCE(tenant_id::text, 'platform')
            ),

    CONSTRAINT ck_website_site_revision
        CHECK (
            revision >= COALESCE(draft_version, 0)
            ),

    CONSTRAINT ck_website_draft_version
        CHECK (
            draft_version IS NULL OR draft_version > 0
            ),

    CONSTRAINT ck_website_published_version
        CHECK (
            published_version IS NULL
                OR (
                draft_version IS NOT NULL
                    AND published_version > 0
                    AND published_version <= draft_version
                )
            ),

    CONSTRAINT ck_website_publication_date
        CHECK (
            (published_version IS NULL)
                =
            (published_at IS NULL)
            )
);

CREATE TABLE public.website_versions
(
    site_key           VARCHAR(36) NOT NULL
        REFERENCES public.website_sites (site_key)
            ON DELETE RESTRICT,

    version            INTEGER     NOT NULL,

    content            JSONB       NOT NULL,

    created_by_user_id UUID
        REFERENCES public.users (id)
            ON DELETE RESTRICT,

    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (site_key, version),

    CONSTRAINT ck_website_version_positive
        CHECK (version > 0),

    CONSTRAINT ck_website_version_content
        CHECK (
            jsonb_typeof(content) = 'object'
                AND octet_length(content::text) <= 131072
            ),

    CONSTRAINT ck_website_version_actor
        CHECK (
            created_by_user_id IS NOT NULL
                OR (site_key = 'platform' AND version = 1)
            )
);

ALTER TABLE public.website_sites
    ADD CONSTRAINT fk_website_draft_version
        FOREIGN KEY (site_key, draft_version)
            REFERENCES public.website_versions (site_key, version);

ALTER TABLE public.website_sites
    ADD CONSTRAINT fk_website_published_version
        FOREIGN KEY (site_key, published_version)
            REFERENCES public.website_versions (site_key, version);

CREATE TABLE public.website_events
(
    site_key       VARCHAR(36) NOT NULL,

    revision       BIGINT      NOT NULL,

    action         VARCHAR(20) NOT NULL,

    version        INTEGER     NOT NULL,

    source_version INTEGER,

    actor_user_id  UUID
        REFERENCES public.users (id)
            ON DELETE RESTRICT,

    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (site_key, revision),

    FOREIGN KEY (site_key, version)
        REFERENCES public.website_versions (site_key, version),

    FOREIGN KEY (site_key, source_version)
        REFERENCES public.website_versions (site_key, version),

    CONSTRAINT ck_website_event_revision
        CHECK (revision > 0),

    CONSTRAINT ck_website_event_action
        CHECK (
            action IN (
            'INITIALIZED',
            'SAVED',
            'PUBLISHED',
            'UNPUBLISHED',
            'RESTORED'
            )
) ,

    CONSTRAINT ck_website_event_source
        CHECK (
            (action = 'RESTORED')
            =
            (source_version IS NOT NULL)
        ),

    CONSTRAINT ck_website_event_actor
        CHECK (
            (
                action = 'INITIALIZED'
                AND site_key = 'platform'
                AND revision = 1
                AND actor_user_id IS NULL
            )
            OR (
                action <> 'INITIALIZED'
                AND actor_user_id IS NOT NULL
            )
        )
);

CREATE INDEX ix_website_published_tenant
    ON public.website_sites (tenant_id) WHERE tenant_id IS NOT NULL
      AND published_version IS NOT NULL;

-- Impede alterações ou exclusões do histórico.

CREATE FUNCTION public.prevent_website_history_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN
    RAISE
EXCEPTION
        'O historico de paginas e imutavel.';
END;
$$;

CREATE TRIGGER trg_website_versions_immutable
    BEFORE UPDATE OR
DELETE
ON public.website_versions
    FOR EACH ROW
EXECUTE FUNCTION public.prevent_website_history_mutation();

CREATE TRIGGER trg_website_events_immutable
    BEFORE UPDATE OR
DELETE
ON public.website_events
    FOR EACH ROW
EXECUTE FUNCTION public.prevent_website_history_mutation();

-- Página institucional inicial.

INSERT INTO public.website_sites (site_key,
                                  tenant_id)
VALUES ('platform', NULL);

INSERT INTO public.website_versions (site_key,
                                     version,
                                     content)
VALUES ('platform',
        1,
        $json$ {
        "name": "SpaFlow",
        "tagline": "Gestão inteligente para o seu estabelecimento",
        "description": "Organize seus serviços, profissionais, agendamentos e financeiro com o SpaFlow.",
        "logoUrl": null,
        "theme": {
            "primaryColor": "#65734B",
        "secondaryColor": "#B59A63",
        "backgroundColor": "#F5F0E6",
        "surfaceColor": "#FFFFFF",
        "textColor": "#243128",
        "headingFont": "SERIF",
        "bodyFont": "SANS",
        "borderRadius": 16
        },
        "hero": {
            "title": "Cuide do seu negócio com SpaFlow",
        "subtitle": "A gestão do seu estabelecimento em um só lugar.",
        "imageUrl": null,
        "buttonLabel": "Cadastre seu estabelecimento",
        "action": "REGISTER"
        },
        "contact": {
            "email": null,
        "whatsappPhone": null
        },
        "city": null,
        "state": null,
        "segment": null,
        "listed": false,
        "sections": [
            {
                "type": "FEATURES",
        "heading": "Gestão simplificada",
        "body": null,
        "enabled": true,
        "cards": [
                    {
                        "title": "Agenda e agendamentos",
        "body": "Organize os atendimentos e a disponibilidade dos profissionais.",
        "imageUrl": null
                    },
           { "title" : "Gestão financeira",
        "body": "Acompanhe recebimentos, pagamentos e despesas.",
        "imageUrl": null
                    },
           { "title" : "Página exclusiva",
        "body": "Apresente seu estabelecimento com sua própria identidade visual.",
        "imageUrl": null
                    }
                ]
            },
           { "type" : "ESTABLISHMENTS",
        "heading": "Conheça os estabelecimentos",
        "body": null,
        "enabled": true,
        "cards": []
            }
        ]
    }
    $json$::jsonb);

UPDATE public.website_sites
SET revision          = 1,
    draft_version     = 1,
    published_version = 1,
    published_at      = now()
WHERE site_key = 'platform';

INSERT INTO public.website_events (site_key,
                                   revision,
                                   action,
                                   version)
VALUES ('platform',
        1,
        'INITIALIZED',
        1);

-- Permissões da aplicação.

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
ON public.website_sites
    TO spaflow_app;

GRANT UPDATE (
              revision,
              draft_version,
              published_version,
              published_at,
              updated_at
    )
    ON public.website_sites
    TO spaflow_app;

GRANT
SELECT,
INSERT
ON public.website_versions,
    public.website_events
    TO spaflow_app;

END IF;

END;
$$;
