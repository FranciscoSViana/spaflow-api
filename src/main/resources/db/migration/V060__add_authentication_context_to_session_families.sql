ALTER TABLE refresh_session_families
    ADD COLUMN authentication_context VARCHAR(16);

UPDATE refresh_session_families
SET authentication_context = 'TENANT'
WHERE tenant_id IS NOT NULL;

-- Famílias legadas sem tenant não possuem contexto
-- comprovado. Revogá-las antes da classificação.

UPDATE refresh_session_families
SET revoked_at             = COALESCE(revoked_at, NOW()),
    revocation_reason      = COALESCE(
            revocation_reason,
            'LOGOUT'
                             ),
    authentication_context = 'PLATFORM'
WHERE tenant_id IS NULL;

ALTER TABLE refresh_session_families
    ALTER COLUMN authentication_context
        SET DEFAULT 'TENANT';

ALTER TABLE refresh_session_families
    ALTER COLUMN authentication_context
        SET NOT NULL;

ALTER TABLE refresh_session_families
    ADD CONSTRAINT ck_refresh_family_authentication_context
        CHECK (
            authentication_context IN (
                                       'PLATFORM',
                                       'TENANT',
                                       'CUSTOMER'
                )
            );

ALTER TABLE refresh_session_families
    ADD CONSTRAINT ck_refresh_family_context_tenant
        CHECK (
            (
                authentication_context = 'TENANT'
                    AND tenant_id IS NOT NULL
                )
                OR
            (
                authentication_context IN (
                                           'PLATFORM',
                                           'CUSTOMER'
                    )
                    AND tenant_id IS NULL
                )
            );
