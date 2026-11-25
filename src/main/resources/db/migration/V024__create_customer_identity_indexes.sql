-- SpaFlow
-- V024: Otimização da resolução de identidade pública

CREATE INDEX ix_customers_tenant_normalized_email
    ON customers (
                  tenant_id,
                  LOWER(BTRIM(email))
        ) WHERE email IS NOT NULL;