ALTER TABLE tenant_settings
    ADD COLUMN public_booking_enabled BOOLEAN NOT NULL DEFAULT FALSE;

COMMENT
ON COLUMN tenant_settings.public_booking_enabled
    IS 'Habilita o agendamento público sem autenticação para o estabelecimento';
