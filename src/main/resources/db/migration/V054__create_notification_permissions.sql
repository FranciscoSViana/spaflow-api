INSERT INTO access_permissions (code,
                                description,
                                scope)
VALUES ('tenant.notification.preferences.read',
        'Consultar preferencias de notificacao',
        'TENANT'),
       ('tenant.notification.preferences.manage',
        'Administrar preferencias de notificacao',
        'TENANT'),
       ('tenant.notification.templates.read',
        'Consultar templates de notificacao',
        'TENANT'),
       ('tenant.notification.templates.manage',
        'Administrar templates de notificacao',
        'TENANT'),
       ('tenant.notification.outbox.read',
        'Consultar notificacoes e tentativas de envio',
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
                 'tenant.notification.preferences.read',
                 'tenant.notification.preferences.manage',
                 'tenant.notification.templates.read',
                 'tenant.notification.templates.manage',
                 'tenant.notification.outbox.read'
    )
    ON CONFLICT DO NOTHING;
