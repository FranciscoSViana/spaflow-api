-- SpaFlow V015
-- Permissão específica para exceções administrativas
-- às regras de antecedência dos agendamentos.

INSERT INTO access_permissions (code,
                                description,
                                scope)
VALUES ('tenant.bookings.policy.override',
        'Autorizar exceções às regras de antecedência dos agendamentos',
        'TENANT') ON CONFLICT (code) DO NOTHING;