ALTER TABLE public.tenant_registration_requests

    ADD COLUMN applicant_type VARCHAR(20),

    ADD COLUMN cnpj VARCHAR(14),

    ADD COLUMN legal_name VARCHAR(250),

    ADD COLUMN trade_name VARCHAR(250),

    ADD COLUMN cnae_code VARCHAR(7);


ALTER TABLE public.tenant_registration_requests

    ADD CONSTRAINT ck_tenant_registration_applicant
        CHECK (

            CASE

                WHEN applicant_type IS NULL THEN
                    cnpj IS NULL
                        AND legal_name IS NULL
                        AND trade_name IS NULL
                        AND cnae_code IS NULL

                WHEN applicant_type = 'INDIVIDUAL' THEN
                    cnpj IS NULL
                        AND legal_name IS NULL
                        AND trade_name IS NULL
                        AND cnae_code IS NULL

                WHEN applicant_type = 'LEGAL_ENTITY' THEN
                    cnpj IS NOT NULL
                        AND cnpj ~ '^[A-Z0-9]{12}[0-9]{2}$'
                AND legal_name IS NOT NULL
                AND length(trim(legal_name)) > 0
                AND legal_name = trim(legal_name)
                AND (
                trade_name IS NULL
                    OR (
                    length(trim(trade_name)) > 0
                        AND trade_name = trim(trade_name)
                    )
                )
                AND (
                cnae_code IS NULL
                    OR cnae_code ~ '^[0-9]{7}$'
                )
    ELSE FALSE

END

);


CREATE FUNCTION public.protect_tenant_registration_applicant()
    RETURNS TRIGGER

    LANGUAGE plpgsql

    SET search_path = pg_catalog, public

AS $function$

BEGIN

    IF
ROW(
        NEW.applicant_type,
        NEW.cnpj,
        NEW.legal_name,
        NEW.trade_name,
        NEW.cnae_code
    )

    IS DISTINCT FROM

    ROW(
        OLD.applicant_type,
        OLD.cnpj,
        OLD.legal_name,
        OLD.trade_name,
        OLD.cnae_code
    )

    THEN

        RAISE EXCEPTION
            'Registration applicant data cannot be modified'

            USING ERRCODE = '23514';

END IF;

RETURN NEW;

END;

$function$;


CREATE TRIGGER trg_protect_tenant_registration_applicant

    BEFORE UPDATE

    ON public.tenant_registration_requests

    FOR EACH ROW
    EXECUTE FUNCTION public.protect_tenant_registration_applicant();


COMMENT
ON COLUMN
    public.tenant_registration_requests.applicant_type

    IS 'Applicant classification. NULL identifies legacy requests.';


COMMENT
ON COLUMN
    public.tenant_registration_requests.cnpj

    IS 'Declared CNPJ supporting numeric and alphanumeric formats.';


COMMENT
ON COLUMN
    public.tenant_registration_requests.legal_name

    IS 'Declared legal entity name. Subject to platform review.';
