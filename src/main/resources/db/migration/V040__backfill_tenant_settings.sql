-- ============================================================
-- V040 - Backfill de configuracoes dos estabelecimentos
--
-- Cria configuracoes padrao exclusivamente para tenants
-- que ainda nao possuem registro em tenant_settings.
--
-- Preserva integralmente configuracoes existentes.
-- ============================================================

INSERT INTO tenant_settings (tenant_id,
                             public_name,
                             address_json,
                             booking_policy_json,
                             payment_policy,
                             pending_ttl_minutes,
                             public_booking_enabled,
                             updated_at)
SELECT t.id,
       t.name,
       '{}'::jsonb, '{}'::jsonb, 'NONE',
       30,
       FALSE,
       NOW()
FROM tenants t
WHERE NOT EXISTS (SELECT 1
                  FROM tenant_settings ts
                  WHERE ts.tenant_id = t.id) ON CONFLICT (tenant_id) DO NOTHING;
