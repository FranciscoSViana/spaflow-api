ALTER TABLE spa_services
    ADD COLUMN IF NOT EXISTS public_visible
    BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE professionals
    ADD COLUMN IF NOT EXISTS public_visible
    BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX IF NOT EXISTS idx_spa_services_public_catalog
    ON spa_services (tenant_id, category_id, name)
    WHERE status = 'ACTIVE'
    AND public_visible = TRUE;

CREATE INDEX IF NOT EXISTS idx_professionals_public_catalog
    ON professionals (tenant_id, full_name)
    WHERE status = 'ACTIVE'
    AND public_visible = TRUE;