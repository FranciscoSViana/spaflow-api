INSERT INTO access_permissions (code,
                                description,
                                scope)
VALUES ('tenant.finance.expense.reversal.execute',
        'Executar reversões de pagamentos de despesas',
        'TENANT') ON CONFLICT (code) DO NOTHING;
