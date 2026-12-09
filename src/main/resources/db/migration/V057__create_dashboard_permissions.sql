INSERT INTO access_permissions (code,
                                description,
                                scope)
VALUES ('tenant.dashboard.operational.read',
        'Consultar indicadores operacionais',
        'TENANT'),
       ('tenant.dashboard.financial.read',
        'Consultar indicadores financeiros',
        'TENANT'),
       ('tenant.dashboard.performance.read',
        'Consultar indicadores de desempenho',
        'TENANT'),
       ('tenant.reports.operational.read',
        'Consultar relatorios operacionais',
        'TENANT'),
       ('tenant.reports.financial.read',
        'Consultar relatorios financeiros',
        'TENANT') ON CONFLICT (code) DO NOTHING;

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id,
       p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.tenant_id IS NOT NULL
  AND r.code = 'TENANT_ADMIN'
  AND r.system_role = TRUE
  AND p.scope = 'TENANT'
  AND p.code IN (
                 'tenant.dashboard.operational.read',
                 'tenant.dashboard.financial.read',
                 'tenant.dashboard.performance.read',
                 'tenant.reports.operational.read',
                 'tenant.reports.financial.read'
    )
    ON CONFLICT DO NOTHING;
