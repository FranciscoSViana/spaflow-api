-- P01.4.1 - Permitir verificação por e-mail OU SMS.

ALTER TABLE public_customer_verifications
    ADD COLUMN verification_channel VARCHAR(10);

-- Compatibilidade com registros eventualmente criados
-- antes da introdução do canal selecionado.
UPDATE public_customer_verifications
SET verification_channel = 'EMAIL'
WHERE verification_channel IS NULL;

ALTER TABLE public_customer_verifications
    ALTER COLUMN verification_channel SET NOT NULL;

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_verification_channel
        CHECK (verification_channel IN ('EMAIL', 'SMS'));

-- A V019 exigia hashes dos dois canais.
-- Agora somente o hash do canal escolhido será obrigatório.
ALTER TABLE public_customer_verifications
    ALTER COLUMN email_code_hash DROP NOT NULL;

ALTER TABLE public_customer_verifications
    ALTER COLUMN sms_code_hash DROP NOT NULL;

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_verification_selected_code
        CHECK (
            (
                verification_channel = 'EMAIL'
                    AND email_code_hash IS NOT NULL
                    AND sms_code_hash IS NULL
                )
                OR
            (
                verification_channel = 'SMS'
                    AND sms_code_hash IS NOT NULL
                    AND email_code_hash IS NULL
                )
            );

ALTER TABLE public_customer_verifications
    ADD CONSTRAINT ck_public_verification_selected_timestamp
        CHECK (
            (
                verification_channel = 'EMAIL'
                    AND sms_verified_at IS NULL
                )
                OR
            (
                verification_channel = 'SMS'
                    AND email_verified_at IS NULL
                )
            );
