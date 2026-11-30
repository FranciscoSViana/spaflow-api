-- Preserva a ocupacao operacional de atendimentos concluidos.
-- O intervalo inclui os buffers anteriores e posteriores.

ALTER TABLE appointments
DROP
CONSTRAINT ex_appointments_no_overlap;

ALTER TABLE appointments
    ADD CONSTRAINT ex_appointments_no_overlap EXCLUDE USING gist (
            tenant_id WITH =,
            professional_id WITH =,
            tstzrange(
                occupied_start_at,
                occupied_end_at,
                '[)'
            ) WITH &&
        )
        WHERE (
            status IN (
                'PENDING_CONFIRMATION',
                'CONFIRMED',
                'COMPLETED'
            )
        );

COMMENT
ON CONSTRAINT ex_appointments_no_overlap
    ON appointments
    IS 'Impede sobreposicao de intervalos operacionais de agendamentos pendentes, confirmados e concluidos.';
