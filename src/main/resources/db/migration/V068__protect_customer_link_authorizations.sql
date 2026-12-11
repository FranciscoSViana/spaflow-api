ALTER TABLE customers
    ADD COLUMN contact_revision BIGINT NOT NULL DEFAULT 0;

ALTER TABLE customers
    ADD CONSTRAINT ck_customer_contact_revision
        CHECK (contact_revision >= 0);

CREATE FUNCTION increment_customer_contact_revision()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF
NEW.email IS DISTINCT FROM OLD.email
        OR NEW.phone IS DISTINCT FROM OLD.phone THEN

        NEW.contact_revision := OLD.contact_revision + 1;

ELSE

        NEW.contact_revision := OLD.contact_revision;

END IF;

RETURN NEW;

END;
$$;

CREATE TRIGGER trg_customer_contact_revision
    BEFORE UPDATE
    ON customers
    FOR EACH ROW
    EXECUTE FUNCTION increment_customer_contact_revision();

ALTER TABLE customer_account_link_authorizations
    ADD COLUMN authorized_by_user_id UUID,
    ADD COLUMN contact_revision BIGINT,
    ADD COLUMN credential_fingerprint VARCHAR(64);

ALTER TABLE customer_account_link_authorizations
    ADD CONSTRAINT fk_customer_link_authorized_by
        FOREIGN KEY (authorized_by_user_id)
            REFERENCES users (id);

ALTER TABLE customer_account_link_authorizations
    ADD CONSTRAINT ck_customer_link_contact_revision
        CHECK (
            contact_revision IS NULL
                OR contact_revision >= 0
            );

ALTER TABLE customer_account_link_authorizations
    ADD CONSTRAINT ck_customer_link_credential_fingerprint
        CHECK (
            credential_fingerprint IS NULL
                OR credential_fingerprint ~ '^[a-f0-9]{64}$'
    );

-- Autorizações anteriores à introdução das novas
-- proteções não poderão ser consumidas.

UPDATE customer_account_link_authorizations
SET revoked_at = GREATEST(NOW(), created_at)
WHERE consumed_at IS NULL
  AND revoked_at IS NULL;

ALTER TABLE customer_account_link_authorizations
    ADD CONSTRAINT ck_customer_link_pending_security
        CHECK (
            consumed_at IS NOT NULL
                OR revoked_at IS NOT NULL
                OR (
                contact_revision IS NOT NULL
                    AND credential_fingerprint IS NOT NULL
                    AND (
                    proof_type <> 'AUTHORIZED_REVIEW'
                        OR authorized_by_user_id IS NOT NULL
                    )
                )
            );
