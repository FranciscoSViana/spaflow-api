INSERT INTO access_permissions (code,
                                description,
                                scope)
VALUES ('tenant.finance.discount.manage',
        'Administrar descontos financeiros',
        'TENANT'),
       ('tenant.finance.refund.execute',
        'Registrar estornos financeiros',
        'TENANT') ON CONFLICT (code) DO NOTHING;


INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id,
       p.code
FROM access_roles r
         JOIN access_permissions p
              ON p.code = 'tenant.finance.discount.manage'
WHERE r.tenant_id IS NOT NULL
  AND r.code = 'TENANT_ADMIN'
  AND r.system_role = TRUE
  AND p.scope = 'TENANT' ON CONFLICT DO NOTHING;
