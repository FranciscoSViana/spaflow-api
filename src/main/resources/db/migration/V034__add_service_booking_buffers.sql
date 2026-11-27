ALTER TABLE spa_services
    ADD COLUMN buffer_before_minutes INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN buffer_after_minutes INTEGER NOT NULL DEFAULT 0;

ALTER TABLE spa_services
    ADD CONSTRAINT ck_spa_services_buffer_before
        CHECK (buffer_before_minutes BETWEEN 0 AND 240),

    ADD CONSTRAINT ck_spa_services_buffer_after
        CHECK (buffer_after_minutes BETWEEN 0 AND 240);

COMMENT
ON COLUMN spa_services.buffer_before_minutes
    IS 'Tempo de preparação anterior ao atendimento, em minutos.';

COMMENT
ON COLUMN spa_services.buffer_after_minutes
    IS 'Tempo operacional posterior ao atendimento, em minutos.';
