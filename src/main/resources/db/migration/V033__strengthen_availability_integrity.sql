-- ============================================================
-- V033 - Strengthen availability integrity
--
-- Objetivos:
-- 1. Garantir integridade referencial multi-tenant.
-- 2. Impedir expedientes sobrepostos no PostgreSQL.
-- 3. Proteger contra inserções e alterações concorrentes.
-- ============================================================

CREATE
EXTENSION IF NOT EXISTS btree_gist;


-- ============================================================
-- 1. Integridade referencial dos expedientes
-- ============================================================

ALTER TABLE availability_weekly_hours
    ADD CONSTRAINT fk_weekly_hours_tenant_professional
        FOREIGN KEY (tenant_id, professional_id)
            REFERENCES professionals (tenant_id, id);


-- ============================================================
-- 2. Integridade referencial dos bloqueios
-- ============================================================

ALTER TABLE availability_blocks
    ADD CONSTRAINT fk_blocks_tenant_professional
        FOREIGN KEY (tenant_id, professional_id)
            REFERENCES professionals (tenant_id, id);


-- ============================================================
-- 3. Impedir sobreposição de expedientes do estabelecimento
-- ============================================================

ALTER TABLE availability_weekly_hours
    ADD CONSTRAINT ex_weekly_hours_spa_overlap EXCLUDE USING gist (
            tenant_id WITH =,
            day_of_week WITH =,
            numrange(
                EXTRACT(EPOCH FROM start_time),
                EXTRACT(EPOCH FROM end_time),
                '[)'
            ) WITH &&
        )
        WHERE (professional_id IS NULL);


-- ============================================================
-- 4. Impedir sobreposição de expedientes do profissional
-- ============================================================

ALTER TABLE availability_weekly_hours
    ADD CONSTRAINT ex_weekly_hours_professional_overlap EXCLUDE USING gist (
            tenant_id WITH =,
            professional_id WITH =,
            day_of_week WITH =,
            numrange(
                EXTRACT(EPOCH FROM start_time),
                EXTRACT(EPOCH FROM end_time),
                '[)'
            ) WITH &&
        )
        WHERE (professional_id IS NOT NULL);