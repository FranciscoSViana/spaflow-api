-- =============================================================
-- SpaFlow
-- V036 - Align service and booking duration constraints
--
-- Objetivo:
-- Alinhar os limites persistidos no PostgreSQL com a política
-- compartilhada ServiceDurationPolicy.
--
-- Duração do serviço: 5 a 480 minutos.
-- Duração personalizada: NULL ou 5 a 480 minutos.
-- Buffers: 0 a 240 minutos.
--
-- Nenhum dado existente será modificado automaticamente.
-- =============================================================


-- =============================================================
-- 1. BLOQUEIO TRANSACIONAL
--
-- Impede alterações concorrentes entre a auditoria dos dados
-- e a substituição das constraints.
--
-- O Flyway deverá executar esta migration em uma transação.
-- =============================================================

LOCK
TABLE
    spa_services,
    professional_services,
    appointments
IN ACCESS EXCLUSIVE MODE;


-- =============================================================
-- 2. AUDITORIA PREVENTIVA
-- =============================================================

DO
$$
DECLARE
invalid_services BIGINT;
    invalid_professional_services
BIGINT;
    invalid_appointments
BIGINT;
BEGIN

SELECT COUNT(*)
INTO invalid_services
FROM spa_services
WHERE duration_minutes NOT BETWEEN 5 AND 480
   OR buffer_before_minutes NOT BETWEEN 0 AND 240
   OR buffer_after_minutes NOT BETWEEN 0 AND 240;


SELECT COUNT(*)
INTO invalid_professional_services
FROM professional_services
WHERE custom_duration_minutes IS NOT NULL
  AND custom_duration_minutes NOT BETWEEN 5 AND 480;


SELECT COUNT(*)
INTO invalid_appointments
FROM appointments
WHERE duration_minutes_snapshot NOT BETWEEN 5 AND 480
   OR buffer_before_minutes_snapshot NOT BETWEEN 0 AND 240
   OR buffer_after_minutes_snapshot NOT BETWEEN 0 AND 240;


IF
invalid_services > 0
        OR invalid_professional_services > 0
        OR invalid_appointments > 0
    THEN

        RAISE EXCEPTION USING

            ERRCODE = '23514',

            MESSAGE =
                'V036: existem registros incompatíveis com os novos limites.',

            DETAIL = FORMAT(
                'spa_services=%s, professional_services=%s, appointments=%s',
                invalid_services,
                invalid_professional_services,
                invalid_appointments
            ),

            HINT =
                'Analise os registros incompatíveis antes de executar novamente a migration. Nenhum dado deve ser alterado automaticamente.';

END IF;

END;
$$;


-- =============================================================
-- 3. CATÁLOGO DE SERVIÇOS
-- =============================================================

ALTER TABLE spa_services

DROP
CONSTRAINT ck_spa_services_duration,

    ADD CONSTRAINT ck_spa_services_duration

        CHECK (
            duration_minutes BETWEEN 5 AND 480
        );


COMMENT
ON CONSTRAINT ck_spa_services_duration
    ON spa_services IS
    'Duração do serviço entre 5 e 480 minutos, inclusive.';


-- =============================================================
-- 4. PERSONALIZAÇÃO POR PROFISSIONAL
-- =============================================================

ALTER TABLE professional_services

DROP
CONSTRAINT ck_professional_services_duration,

    ADD CONSTRAINT ck_professional_services_duration

        CHECK (
            custom_duration_minutes IS NULL
            OR custom_duration_minutes BETWEEN 5 AND 480
        );


COMMENT
ON CONSTRAINT ck_professional_services_duration
    ON professional_services IS
    'Duração personalizada opcional, entre 5 e 480 minutos.';


-- =============================================================
-- 5. SNAPSHOTS DOS AGENDAMENTOS
-- =============================================================

ALTER TABLE appointments

DROP
CONSTRAINT ck_appointments_duration,

    ADD CONSTRAINT ck_appointments_duration

        CHECK (

            duration_minutes_snapshot
                BETWEEN 5 AND 480

            AND buffer_before_minutes_snapshot
                BETWEEN 0 AND 240

            AND buffer_after_minutes_snapshot
                BETWEEN 0 AND 240

        );


COMMENT
ON CONSTRAINT ck_appointments_duration
    ON appointments IS
    'Snapshot de duração entre 5 e 480 minutos e buffers entre 0 e 240 minutos.';


-- =============================================================
-- FIM DA MIGRATION V036
-- =============================================================