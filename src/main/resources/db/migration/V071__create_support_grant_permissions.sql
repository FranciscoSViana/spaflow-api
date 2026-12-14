-- ============================================================
-- SPAFLOW
-- V071 - Permissoes especificas por concessao de suporte
-- ============================================================

-- ============================================================
-- 1. CATALOGO DE PERMISSOES ELEGIVEIS
-- ============================================================

CREATE TABLE access_support_allowed_permissions
(
    permission_code VARCHAR(150) PRIMARY KEY
        REFERENCES access_permissions (code)
            ON DELETE RESTRICT,

    enabled         BOOLEAN     NOT NULL DEFAULT TRUE,

    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT
ON TABLE access_support_allowed_permissions IS
    'Catalogo restritivo de permissoes elegiveis para suporte temporario.';

COMMENT
ON COLUMN access_support_allowed_permissions.enabled IS
    'Define se a permissao pode produzir autorizacoes temporarias de suporte.';


-- ============================================================
-- 2. VALIDACAO DO ESCOPO DAS PERMISSOES ELEGIVEIS
-- ============================================================

CREATE FUNCTION validate_support_allowed_permission()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF
NOT EXISTS (
        SELECT 1
        FROM access_permissions
        WHERE code = NEW.permission_code
          AND scope = 'TENANT'
    ) THEN

        RAISE EXCEPTION
            'Somente permissoes TENANT podem ser elegiveis para suporte'
            USING ERRCODE = '23514';

END IF;

RETURN NEW;

END;
$$;

CREATE TRIGGER trg_validate_support_allowed_permission
    BEFORE INSERT OR
UPDATE
    ON access_support_allowed_permissions
    FOR EACH ROW
    EXECUTE FUNCTION validate_support_allowed_permission();


-- ============================================================
-- 3. PERMISSOES VINCULADAS A CONCESSAO
-- ============================================================

CREATE TABLE access_support_grant_permissions
(
    grant_id        UUID         NOT NULL
        REFERENCES access_support_grants (id)
            ON DELETE RESTRICT,

    permission_code VARCHAR(150) NOT NULL
        REFERENCES access_support_allowed_permissions (
                                                       permission_code
            )
            ON DELETE RESTRICT,

    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT pk_access_support_grant_permissions
        PRIMARY KEY (
                     grant_id,
                     permission_code
            )
);

COMMENT
ON TABLE access_support_grant_permissions IS
    'Permissoes explicitamente selecionadas para uma concessao temporaria de suporte.';

CREATE INDEX ix_support_grant_permissions_code
    ON access_support_grant_permissions (
                                         permission_code,
                                         grant_id
        );


-- ============================================================
-- 4. VALIDACAO DAS PERMISSOES CONCEDIDAS
-- ============================================================

CREATE FUNCTION validate_support_grant_permission()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF
NOT EXISTS (
        SELECT 1
        FROM access_support_allowed_permissions allowed
        JOIN access_permissions permission
          ON permission.code = allowed.permission_code
        WHERE allowed.permission_code = NEW.permission_code
          AND allowed.enabled = TRUE
          AND permission.scope = 'TENANT'
    ) THEN

        RAISE EXCEPTION
            'Permissao nao elegivel para suporte temporario'
            USING ERRCODE = '23514';

END IF;

    IF
NOT EXISTS (
        SELECT 1
        FROM access_support_grants grant_record
        WHERE grant_record.id = NEW.grant_id
          AND grant_record.revoked_at IS NULL
          AND grant_record.expires_at > clock_timestamp()
    ) THEN

        RAISE EXCEPTION
            'Permissoes exigem uma concessao de suporte ativa'
            USING ERRCODE = '23514';

END IF;

RETURN NEW;

END;
$$;

CREATE TRIGGER trg_validate_support_grant_permission
    BEFORE INSERT
    ON access_support_grant_permissions
    FOR EACH ROW
    EXECUTE FUNCTION validate_support_grant_permission();


-- ============================================================
-- 5. PRESERVACAO DO HISTORICO DAS PERMISSOES
-- ============================================================

CREATE FUNCTION prevent_support_grant_permission_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    RAISE
EXCEPTION
        'Permissoes concedidas de suporte nao podem ser alteradas ou excluidas'
        USING ERRCODE = '23514';

END;
$$;

CREATE TRIGGER trg_prevent_support_grant_permission_mutation
    BEFORE UPDATE OR
DELETE
ON access_support_grant_permissions
    FOR EACH ROW
    EXECUTE FUNCTION prevent_support_grant_permission_mutation();


-- ============================================================
-- 6. POLITICA INICIAL DE MENOR PRIVILEGIO
-- ============================================================

INSERT INTO access_support_allowed_permissions (permission_code,
                                                enabled)
VALUES ('tenant.availability.read', TRUE),
       ('tenant.bookings.read', TRUE),
       ('tenant.professionals.read', TRUE),
       ('tenant.services.read', TRUE),
       ('tenant.settings.read', TRUE);


-- ============================================================
-- 7. TRATAMENTO SEGURO DAS CONCESSOES LEGADAS
-- ============================================================
--
-- Nenhuma permissao individual ALLOW sera convertida
-- automaticamente em permissao temporaria de suporte.
--
-- Concessoes legadas ativas serao revogadas, preservando
-- seus registros e registrando a alteracao na auditoria.
--
-- ============================================================

WITH revoked_grants AS (

UPDATE access_support_grants

SET revoked_at = clock_timestamp()

WHERE revoked_at IS NULL
  AND expires_at > clock_timestamp() RETURNING
        id,
        user_id,
        tenant_id,
        granted_by,
        revoked_at
)

INSERT
INTO access_audit_events (id,
                          actor_user_id,
                          target_user_id,
                          tenant_id,
                          action,
                          details,
                          created_at)

SELECT gen_random_uuid(),
       NULL,
       revoked_grants.user_id,
       revoked_grants.tenant_id,
       'SUPPORT_GRANT_REVOKED_BY_MIGRATION',

       jsonb_build_object(
               'grantId',
               revoked_grants.id,
               'originalGrantedBy',
               revoked_grants.granted_by,
               'revokedAt',
               revoked_grants.revoked_at,
               'migration',
               'V071',
               'reason',
               'SUPPORT_PERMISSION_MODEL_CHANGED'
       ),

       revoked_grants.revoked_at

FROM revoked_grants;


-- ============================================================
-- FIM DA MIGRATION V071
-- ============================================================