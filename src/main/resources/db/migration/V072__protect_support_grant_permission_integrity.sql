-- ============================================================
-- SPAFLOW
-- V072 - Integridade das permissoes temporarias de suporte
-- ============================================================


-- ============================================================
-- 1. IDENTIFICACAO DA TRANSACAO DE CRIACAO
-- ============================================================

ALTER TABLE access_support_grants
    ADD COLUMN creation_transaction_id XID8;


-- Registros anteriores permanecem sem identificador.
-- Novas permissoes nao poderao ser adicionadas a esses registros.

COMMENT
ON COLUMN
    access_support_grants.creation_transaction_id
IS
    'Identificador da transacao responsavel pela criacao da concessao.';


-- ============================================================
-- 2. REGISTRAR A TRANSACAO DE CRIACAO
-- ============================================================

CREATE FUNCTION register_support_grant_creation_transaction()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    NEW.creation_transaction_id
:=
        pg_current_xact_id();

RETURN NEW;

END;
$$;


CREATE TRIGGER trg_register_support_grant_creation_transaction

    BEFORE INSERT
    ON access_support_grants

    FOR EACH ROW
    EXECUTE FUNCTION register_support_grant_creation_transaction();


-- ============================================================
-- 3. PROTEGER IDENTIFICADOR DA TRANSACAO
-- ============================================================

CREATE FUNCTION protect_support_grant_creation_transaction()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF
NEW.creation_transaction_id
        IS DISTINCT FROM OLD.creation_transaction_id
    THEN

        RAISE EXCEPTION
            'A transacao de criacao da concessao e imutavel'
            USING ERRCODE = '23514';

END IF;

RETURN NEW;

END;
$$;


CREATE TRIGGER trg_protect_support_grant_creation_transaction

    BEFORE UPDATE
    ON access_support_grants

    FOR EACH ROW
    EXECUTE FUNCTION protect_support_grant_creation_transaction();


-- ============================================================
-- 4. IMPEDIR INCLUSAO POSTERIOR DE PERMISSOES
-- ============================================================

CREATE FUNCTION enforce_support_grant_permission_creation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
DECLARE

grant_transaction_id XID8;

BEGIN

SELECT g.creation_transaction_id

INTO grant_transaction_id

FROM access_support_grants g

WHERE g.id = NEW.grant_id
    FOR UPDATE;


IF
NOT FOUND THEN

        RAISE EXCEPTION
            'Concessao de suporte inexistente'
            USING ERRCODE = '23503';

END IF;


    IF
grant_transaction_id IS NULL
        OR grant_transaction_id
            IS DISTINCT FROM pg_current_xact_id()
    THEN

        RAISE EXCEPTION
            'Permissoes somente podem ser adicionadas na criacao da concessao'
            USING ERRCODE = '23514';

END IF;


RETURN NEW;

END;
$$;


CREATE TRIGGER trg_enforce_support_grant_permission_creation

    BEFORE INSERT
    ON access_support_grant_permissions

    FOR EACH ROW
    EXECUTE FUNCTION enforce_support_grant_permission_creation();


-- ============================================================
-- 5. EXIGIR PERMISSOES AO FINAL DA TRANSACAO
-- ============================================================

CREATE FUNCTION enforce_support_grant_required_permissions()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF
NOT EXISTS (

        SELECT 1

        FROM access_support_grant_permissions gp

        WHERE gp.grant_id = NEW.id

    ) THEN

        RAISE EXCEPTION
            'Uma concessao de suporte exige pelo menos uma permissao'
            USING ERRCODE = '23514';

END IF;


RETURN NULL;

END;
$$;


CREATE
CONSTRAINT TRIGGER
    trg_enforce_support_grant_required_permissions

    AFTER INSERT
    ON access_support_grants

    DEFERRABLE INITIALLY DEFERRED

    FOR EACH ROW

    EXECUTE FUNCTION
        enforce_support_grant_required_permissions();


-- ============================================================
-- FIM DA MIGRATION V072
-- ============================================================