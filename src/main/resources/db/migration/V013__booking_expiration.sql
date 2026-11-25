-- V013__booking_expiration.sql
-- Prazo de expiração calculado no momento da solicitação.

ALTER TABLE appointments
    ADD COLUMN expires_at TIMESTAMPTZ;

-- Preserva os agendamentos pendentes existentes,
-- aplicando a política atual de cada estabelecimento.
UPDATE appointments a
SET expires_at = a.created_at
    + (
                     COALESCE(s.pending_ttl_minutes, 30)
                         * INTERVAL '1 minute'
                     ) FROM tenants t
LEFT JOIN tenant_settings s
ON s.tenant_id = t.id
WHERE a.tenant_id = t.id
  AND a.status = 'PENDING_CONFIRMATION';

-- Permite o novo status EXPIRED.
ALTER TABLE appointments
DROP
CONSTRAINT ck_appointments_status;

ALTER TABLE appointments
    ADD CONSTRAINT ck_appointments_status
        CHECK (
            status IN (
                       'PENDING_CONFIRMATION',
                       'CONFIRMED',
                       'CANCELLED',
                       'COMPLETED',
                       'NO_SHOW',
                       'EXPIRED'
                )
            );

-- Atualiza os status permitidos no histórico.
ALTER TABLE appointment_status_history
DROP
CONSTRAINT ck_appointment_history_previous_status;

ALTER TABLE appointment_status_history
    ADD CONSTRAINT ck_appointment_history_previous_status
        CHECK (
            previous_status IS NULL
                OR previous_status IN (
                                       'PENDING_CONFIRMATION',
                                       'CONFIRMED',
                                       'CANCELLED',
                                       'COMPLETED',
                                       'NO_SHOW',
                                       'EXPIRED'
                )
            );

ALTER TABLE appointment_status_history
DROP
CONSTRAINT ck_appointment_history_new_status;

ALTER TABLE appointment_status_history
    ADD CONSTRAINT ck_appointment_history_new_status
        CHECK (
            new_status IN (
                           'PENDING_CONFIRMATION',
                           'CONFIRMED',
                           'CANCELLED',
                           'COMPLETED',
                           'NO_SHOW',
                           'EXPIRED'
                )
            );

-- Otimiza a busca por agendamentos pendentes vencidos.
CREATE INDEX ix_appointments_pending_expiration
    ON appointments (expires_at) WHERE status = 'PENDING_CONFIRMATION';

-- Agendamentos pendentes precisam possuir prazo de expiração.
ALTER TABLE appointments
    ADD CONSTRAINT ck_appointments_pending_expiration
        CHECK (
            status <> 'PENDING_CONFIRMATION'
                OR expires_at IS NOT NULL
            );
