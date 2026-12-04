-- ============================================================
-- V037 - Refresh session integrity
-- ============================================================
-- Objetivos:
-- 1. Garantir correspondência entre sessão e família.
-- 2. Preservar escopos com tenant_id nulo.
-- 3. Proteger a cadeia de rotação dos refresh tokens.
-- 4. Impedir inconsistências estruturais de credenciais.
-- ============================================================

SET LOCAL lock_timeout = '15s';
SET LOCAL statement_timeout = '120s';

-- Impede alterações concorrentes durante a validação
-- e a criação das constraints.

LOCK
TABLE
    tenants,
    refresh_session_families,
    refresh_sessions
IN ACCESS EXCLUSIVE MODE;

-- ============================================================
-- 1. Auditoria defensiva dos registros existentes
-- ============================================================

DO
$$
BEGIN

    IF
EXISTS (
        SELECT 1
        FROM tenants
        WHERE id =
            '00000000-0000-0000-0000-000000000000'::uuid
    ) THEN
        RAISE EXCEPTION
            'V037: UUID reservado utilizado por um tenant.';
END IF;

    IF
EXISTS (
        SELECT 1
        FROM refresh_sessions s
        LEFT JOIN refresh_session_families f
            ON f.id = s.family_id
        WHERE f.id IS NULL
           OR s.user_id IS DISTINCT FROM f.user_id
           OR s.tenant_id IS DISTINCT FROM f.tenant_id
    ) THEN
        RAISE EXCEPTION
            'V037: Sessao inconsistente com sua familia.';
END IF;

    IF
EXISTS (
        SELECT 1
        FROM refresh_sessions s
        LEFT JOIN refresh_sessions successor
            ON successor.id = s.replaced_by_session_id
        WHERE s.replaced_by_session_id IS NOT NULL
          AND (
              successor.id IS NULL
              OR s.family_id IS DISTINCT FROM successor.family_id
              OR s.user_id IS DISTINCT FROM successor.user_id
              OR s.tenant_id IS DISTINCT FROM successor.tenant_id
              OR s.id = s.replaced_by_session_id
              OR s.revoked_at IS NULL
          )
    ) THEN
        RAISE EXCEPTION
            'V037: Cadeia de substituicao inconsistente.';
END IF;

    IF
EXISTS (
        SELECT 1
        FROM refresh_sessions
        WHERE token_hash::text !~ '^[0-9a-f]{64}$'
           OR expires_at <= created_at
           OR revoked_at < created_at
    ) THEN
        RAISE EXCEPTION
            'V037: Hash ou datas de sessao invalidos.';
END IF;

    IF
EXISTS (
        SELECT 1
        FROM refresh_sessions
        WHERE replaced_by_session_id IS NOT NULL
        GROUP BY replaced_by_session_id
        HAVING COUNT(*) > 1
    ) THEN
        RAISE EXCEPTION
            'V037: Sessao sucessora compartilhada.';
END IF;

    IF
EXISTS (
        SELECT 1
        FROM refresh_session_families f
        JOIN refresh_sessions s
            ON s.family_id = f.id
        WHERE f.revoked_at IS NOT NULL
          AND s.revoked_at IS NULL
    ) THEN
        RAISE EXCEPTION
            'V037: Familia revogada possui sessao nao revogada.';
END IF;

END;
$$;

-- ============================================================
-- 2. Reservar identificador de escopo global
-- ============================================================

ALTER TABLE tenants
    ADD CONSTRAINT ck_tenants_reserved_scope_id
        CHECK (
            id <> '00000000-0000-0000-0000-000000000000'::uuid
    );

-- ============================================================
-- 3. Normalizar escopo das famílias
-- ============================================================

ALTER TABLE refresh_session_families
    ADD COLUMN tenant_scope_id uuid
        GENERATED ALWAYS AS (
            COALESCE(
                    tenant_id,
                    '00000000-0000-0000-0000-000000000000' ::uuid
            )
            ) STORED NOT NULL;

ALTER TABLE refresh_session_families
    ADD CONSTRAINT uq_refresh_family_identity_scope
        UNIQUE (
                id,
                user_id,
                tenant_scope_id
            );

-- ============================================================
-- 4. Normalizar escopo das sessões
-- ============================================================

ALTER TABLE refresh_sessions
    ADD COLUMN tenant_scope_id uuid
        GENERATED ALWAYS AS (
            COALESCE(
                    tenant_id,
                    '00000000-0000-0000-0000-000000000000' ::uuid
            )
            ) STORED NOT NULL;

-- ============================================================
-- 5. Garantir correspondência entre sessão e família
-- ============================================================

ALTER TABLE refresh_sessions
    ADD CONSTRAINT fk_refresh_session_family_identity
        FOREIGN KEY (
                     family_id,
                     user_id,
                     tenant_scope_id
            )
            REFERENCES refresh_session_families (
                                                 id,
                                                 user_id,
                                                 tenant_scope_id
                )
            ON DELETE RESTRICT;

-- ============================================================
-- 6. Proteger cadeia de substituição
-- ============================================================

ALTER TABLE refresh_sessions
    ADD CONSTRAINT uq_refresh_session_family_identity
        UNIQUE (
                id,
                family_id,
                user_id,
                tenant_scope_id
            );

ALTER TABLE refresh_sessions
    ADD CONSTRAINT fk_refresh_session_successor_identity
        FOREIGN KEY (
                     replaced_by_session_id,
                     family_id,
                     user_id,
                     tenant_scope_id
            )
            REFERENCES refresh_sessions (
                                         id,
                                         family_id,
                                         user_id,
                                         tenant_scope_id
                )
            ON DELETE NO ACTION
            DEFERRABLE INITIALLY DEFERRED;

-- Uma sessão não pode substituir a si mesma.

ALTER TABLE refresh_sessions
    ADD CONSTRAINT ck_refresh_session_not_self_replaced
        CHECK (
            replaced_by_session_id IS NULL
                OR replaced_by_session_id <> id
            );

-- Uma sessão substituída deve estar revogada.

ALTER TABLE refresh_sessions
    ADD CONSTRAINT ck_refresh_session_replaced_revoked
        CHECK (
            replaced_by_session_id IS NULL
                OR revoked_at IS NOT NULL
            );

-- Cada sucessor pode possuir somente um predecessor.
-- PostgreSQL permite múltiplos valores NULL nesta UNIQUE.

ALTER TABLE refresh_sessions
    ADD CONSTRAINT uq_refresh_session_successor
        UNIQUE (replaced_by_session_id);

-- ============================================================
-- 7. Proteger formato do hash
-- ============================================================

ALTER TABLE refresh_sessions
    ADD CONSTRAINT ck_refresh_session_hash_format
        CHECK (
            token_hash::text ~ '^[0-9a-f]{64}$'
    );

-- ============================================================
-- 8. Proteger consistência temporal
-- ============================================================

ALTER TABLE refresh_sessions
    ADD CONSTRAINT ck_refresh_session_revocation_time
        CHECK (
            revoked_at IS NULL
                OR revoked_at >= created_at
            );

-- ============================================================
-- 9. Documentação
-- ============================================================

COMMENT
ON COLUMN refresh_session_families.tenant_scope_id IS
    'Escopo normalizado da familia para integridade referencial.';

COMMENT
ON COLUMN refresh_sessions.tenant_scope_id IS
    'Escopo normalizado da sessao para integridade referencial.';

COMMENT
ON CONSTRAINT fk_refresh_session_family_identity
    ON refresh_sessions IS
    'Garante correspondencia de familia, usuario e escopo.';

COMMENT
ON CONSTRAINT fk_refresh_session_successor_identity
    ON refresh_sessions IS
    'Garante que o sucessor pertence ao mesmo contexto de sessao.';
