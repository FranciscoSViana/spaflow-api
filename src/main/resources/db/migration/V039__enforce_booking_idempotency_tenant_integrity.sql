-- ============================================================
-- V039 - Enforce booking idempotency tenant integrity
-- ============================================================

-- Impede alterações concorrentes durante a validação
-- e substituição da constraint.

LOCK
TABLE appointments
    IN SHARE ROW EXCLUSIVE MODE;

LOCK
TABLE booking_idempotency
    IN ACCESS EXCLUSIVE MODE;

-- Validação preventiva dos registros existentes.
-- booking_id nulo permanece permitido.

DO
$$
BEGIN

    IF
EXISTS (
        SELECT 1
        FROM booking_idempotency bi
        LEFT JOIN appointments a
            ON a.id = bi.booking_id
        WHERE bi.booking_id IS NOT NULL
          AND (
              a.id IS NULL
              OR bi.tenant_id IS DISTINCT FROM a.tenant_id
          )
    ) THEN

        RAISE EXCEPTION
            'Booking idempotency contains invalid tenant references';

END IF;

END
$$;

-- Remove a foreign key que valida somente o booking_id.

ALTER TABLE booking_idempotency
DROP
CONSTRAINT fk_booking_idempotency_booking;

-- Reutiliza a constraint UNIQUE existente:
-- uq_appointments_tenant_id (tenant_id, id).

ALTER TABLE booking_idempotency
    ADD CONSTRAINT fk_booking_idempotency_booking
        FOREIGN KEY (tenant_id, booking_id)
            REFERENCES appointments (tenant_id, id);
