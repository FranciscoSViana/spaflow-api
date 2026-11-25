-- SpaFlow V12
-- Controle de acesso granular.

CREATE TABLE access_permissions
(
    code        VARCHAR(100) PRIMARY KEY,
    description VARCHAR(240) NOT NULL,
    scope       VARCHAR(12)  NOT NULL
        CHECK (scope IN ('PLATFORM', 'TENANT'))
);

CREATE TABLE access_roles
(
    id             UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    tenant_id      UUID
        REFERENCES tenants (id) ON DELETE RESTRICT,

    code           VARCHAR(80)  NOT NULL,
    display_name   VARCHAR(120) NOT NULL,

    system_role    BOOLEAN      NOT NULL DEFAULT false,
    protected_role BOOLEAN      NOT NULL DEFAULT false,

    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CONSTRAINT uk_access_role_id_tenant
        UNIQUE (id, tenant_id),

    CONSTRAINT ck_role_code
        CHECK (code ~ '^[A-Z][A-Z0-9_]{1,79}$'
)
    );

CREATE UNIQUE INDEX ux_access_roles_platform_code
    ON access_roles (code) WHERE tenant_id IS NULL;

CREATE UNIQUE INDEX ux_access_roles_tenant_code
    ON access_roles (tenant_id, code) WHERE tenant_id IS NOT NULL;

CREATE TABLE access_role_permissions
(
    role_id         UUID         NOT NULL
        REFERENCES access_roles (id) ON DELETE CASCADE,

    permission_code VARCHAR(100) NOT NULL
        REFERENCES access_permissions (code)
            ON DELETE RESTRICT,

    PRIMARY KEY (role_id, permission_code)
);

CREATE TABLE platform_access_memberships
(
    user_id    UUID PRIMARY KEY
        REFERENCES users (id) ON DELETE RESTRICT,

    role_id    UUID        NOT NULL
        REFERENCES access_roles (id) ON DELETE RESTRICT,

    status     VARCHAR(12) NOT NULL DEFAULT 'ACTIVE'
        CHECK (status IN (
                          'ACTIVE', 'SUSPENDED', 'REVOKED'
            )),

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE tenant_access_assignments
(
    tenant_id  UUID        NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    user_id    UUID        NOT NULL
        REFERENCES users (id) ON DELETE RESTRICT,

    role_id    UUID        NOT NULL
        REFERENCES access_roles (id) ON DELETE RESTRICT,

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    PRIMARY KEY (tenant_id, user_id, role_id),

    FOREIGN KEY (tenant_id, user_id)
        REFERENCES tenant_memberships (tenant_id, user_id)
        ON DELETE CASCADE,

    FOREIGN KEY (role_id, tenant_id)
        REFERENCES access_roles (id, tenant_id)
        ON DELETE RESTRICT
);

CREATE INDEX ix_tenant_access_assignments_role
    ON tenant_access_assignments (role_id);

CREATE TABLE access_user_overrides
(
    id              UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    user_id         UUID         NOT NULL
        REFERENCES users (id) ON DELETE RESTRICT,

    tenant_id       UUID
        REFERENCES tenants (id) ON DELETE RESTRICT,

    permission_code VARCHAR(100) NOT NULL
        REFERENCES access_permissions (code)
            ON DELETE RESTRICT,

    effect          VARCHAR(5)   NOT NULL
        CHECK (effect IN ('ALLOW', 'DENY')),

    granted_by      UUID
                                 REFERENCES users (id) ON DELETE SET NULL,

    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX ux_access_overrides_platform
    ON access_user_overrides (user_id, permission_code) WHERE tenant_id IS NULL;

CREATE UNIQUE INDEX ux_access_overrides_tenant
    ON access_user_overrides (
                              user_id, tenant_id, permission_code
        ) WHERE tenant_id IS NOT NULL;

CREATE INDEX ix_access_overrides_tenant_user
    ON access_user_overrides (tenant_id, user_id);

CREATE TABLE access_support_grants
(
    id         UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    user_id    UUID         NOT NULL
        REFERENCES users (id) ON DELETE RESTRICT,

    tenant_id  UUID         NOT NULL
        REFERENCES tenants (id) ON DELETE RESTRICT,

    granted_by UUID         NOT NULL
        REFERENCES users (id) ON DELETE RESTRICT,

    reason     VARCHAR(500) NOT NULL,

    expires_at TIMESTAMPTZ  NOT NULL,
    revoked_at TIMESTAMPTZ,

    created_at TIMESTAMPTZ  NOT NULL DEFAULT now(),

    CHECK (length(trim(reason)) > 0),
    CHECK (expires_at > created_at)
);

CREATE INDEX ix_access_support_active
    ON access_support_grants (
                              user_id, tenant_id, expires_at
        ) WHERE revoked_at IS NULL;

CREATE TABLE access_audit_events
(
    id             UUID PRIMARY KEY      DEFAULT gen_random_uuid(),

    actor_user_id  UUID
                                REFERENCES users (id) ON DELETE SET NULL,

    target_user_id UUID
                                REFERENCES users (id) ON DELETE SET NULL,

    tenant_id      UUID
                                REFERENCES tenants (id) ON DELETE SET NULL,

    action         VARCHAR(100) NOT NULL,

    details        JSONB        NOT NULL DEFAULT '{}'::jsonb,

    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE INDEX ix_access_audit_tenant_created
    ON access_audit_events (tenant_id, created_at DESC);

CREATE INDEX ix_access_audit_actor_created
    ON access_audit_events (actor_user_id, created_at DESC);

INSERT INTO access_permissions
    (code, description, scope)
VALUES
-- Administração da plataforma
('platform.tenants.read',
 'Consultar estabelecimentos', 'PLATFORM'),

('platform.tenants.manage',
 'Administrar estabelecimentos', 'PLATFORM'),

('platform.users.manage',
 'Administrar usuários globais', 'PLATFORM'),

('platform.roles.manage',
 'Gerenciar permissões globais', 'PLATFORM'),

('platform.support.grant',
 'Autorizar suporte aos spas', 'PLATFORM'),

('platform.audit.read',
 'Consultar auditoria global', 'PLATFORM'),

('platform.finance.read',
 'Consultar financeiro da plataforma', 'PLATFORM'),

('platform.finance.manage',
 'Gerenciar financeiro da plataforma', 'PLATFORM'),

-- Configurações do spa
('tenant.settings.read',
 'Consultar configurações', 'TENANT'),

('tenant.settings.manage',
 'Alterar configurações', 'TENANT'),

('tenant.domains.manage',
 'Gerenciar domínios', 'TENANT'),

-- Funcionários e permissões
('tenant.users.read',
 'Consultar equipe', 'TENANT'),

('tenant.users.manage',
 'Gerenciar equipe', 'TENANT'),

('tenant.roles.manage',
 'Gerenciar cargos e permissões', 'TENANT'),

-- Clientes
('tenant.customers.read',
 'Consultar clientes', 'TENANT'),

('tenant.customers.create',
 'Cadastrar clientes', 'TENANT'),

('tenant.customers.update',
 'Alterar clientes', 'TENANT'),

-- Serviços
('tenant.services.read',
 'Consultar serviços', 'TENANT'),

('tenant.services.manage',
 'Gerenciar serviços', 'TENANT'),

-- Profissionais
('tenant.professionals.read',
 'Consultar profissionais', 'TENANT'),

('tenant.professionals.manage',
 'Gerenciar profissionais', 'TENANT'),

-- Disponibilidade
('tenant.availability.read',
 'Consultar disponibilidade', 'TENANT'),

('tenant.availability.manage',
 'Gerenciar disponibilidade', 'TENANT'),

-- Agendamentos
('tenant.bookings.read',
 'Consultar agendamentos', 'TENANT'),

('tenant.bookings.create',
 'Criar agendamentos', 'TENANT'),

('tenant.bookings.manage',
 'Alterar agendamentos', 'TENANT'),

-- Financeiro
('tenant.finance.read',
 'Consultar finanças', 'TENANT'),

('tenant.finance.expense.create',
 'Cadastrar despesas', 'TENANT'),

('tenant.finance.manage',
 'Administrar finanças', 'TENANT'),

('tenant.finance.payment.approve',
 'Aprovar pagamentos', 'TENANT'),

('tenant.finance.payment.execute',
 'Executar pagamentos', 'TENANT'),

-- Relatórios
('tenant.reports.read',
 'Consultar relatórios', 'TENANT'),

('tenant.reports.export',
 'Exportar relatórios', 'TENANT'),

-- Auditoria
('tenant.audit.read',
 'Consultar auditoria do spa', 'TENANT');

INSERT INTO access_roles (tenant_id,
                          code,
                          display_name,
                          system_role,
                          protected_role)
VALUES (NULL,
        'PLATFORM_OWNER',
        'Proprietário da plataforma',
        true,
        true),
       (NULL,
        'PLATFORM_ADMIN',
        'Administrador da plataforma',
        true,
        false),
       (NULL,
        'PLATFORM_SUPPORT',
        'Suporte da plataforma',
        true,
        false),
       (NULL,
        'PLATFORM_AUDITOR',
        'Auditor da plataforma',
        true,
        false);

INSERT INTO platform_access_memberships (user_id,
                                         role_id)
SELECT pa.user_id,
       ar.id
FROM platform_administrators pa
         JOIN access_roles ar
              ON ar.code = 'PLATFORM_ADMIN'
                  AND ar.tenant_id IS NULL ON CONFLICT (user_id) DO NOTHING;

INSERT INTO access_roles (tenant_id,
                          code,
                          display_name,
                          system_role,
                          protected_role)
SELECT t.id,
       roles.code,
       roles.display_name,
       true,
       roles.protected
FROM tenants t
         CROSS JOIN (VALUES ('TENANT_OWNER',
                             'Proprietário do spa',
                             true),
                            ('TENANT_ADMIN',
                             'Administrador do spa',
                             false),
                            ('TENANT_MANAGER',
                             'Gerente do spa',
                             false),
                            ('TENANT_STAFF',
                             'Colaborador',
                             false)) AS roles(code, display_name, protected);

INSERT INTO tenant_access_assignments (tenant_id,
                                       user_id,
                                       role_id)
SELECT tm.tenant_id,
       tm.user_id,
       ar.id
FROM tenant_memberships tm
         JOIN access_roles ar
              ON ar.tenant_id = tm.tenant_id
                  AND ar.code = tm.role;

-- Administrador da plataforma:
-- permissões globais, exceto gestão de papéis globais.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'PLATFORM_ADMIN'
  AND r.tenant_id IS NULL
  AND p.scope = 'PLATFORM'
  AND p.code NOT IN ('platform.roles.manage');


-- Suporte técnico da plataforma.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'PLATFORM_SUPPORT'
  AND r.tenant_id IS NULL
  AND p.code IN (
    'platform.tenants.read'
    );


-- Auditor da plataforma.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'PLATFORM_AUDITOR'
  AND r.tenant_id IS NULL
  AND p.code IN (
                 'platform.tenants.read',
                 'platform.audit.read'
    );


-- Administrador de spa.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'TENANT_ADMIN'
  AND r.tenant_id IS NOT NULL
  AND p.scope = 'TENANT'
  AND p.code NOT IN (
                     'tenant.roles.manage',
                     'tenant.finance.payment.execute'
    );


-- Gerente de spa.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'TENANT_MANAGER'
  AND r.tenant_id IS NOT NULL
  AND p.code IN (
                 'tenant.customers.read',
                 'tenant.customers.create',
                 'tenant.customers.update',
                 'tenant.services.read',
                 'tenant.services.manage',
                 'tenant.professionals.read',
                 'tenant.professionals.manage',
                 'tenant.availability.read',
                 'tenant.availability.manage',
                 'tenant.bookings.read',
                 'tenant.bookings.create',
                 'tenant.bookings.manage',
                 'tenant.reports.read'
    );


-- Funcionário.

INSERT INTO access_role_permissions (role_id,
                                     permission_code)
SELECT r.id, p.code
FROM access_roles r
         CROSS JOIN access_permissions p
WHERE r.code = 'TENANT_STAFF'
  AND r.tenant_id IS NOT NULL
  AND p.code IN (
                 'tenant.customers.read',
                 'tenant.bookings.read',
                 'tenant.bookings.create',
                 'tenant.availability.read',
                 'tenant.services.read'
    );

CREATE
OR REPLACE FUNCTION validate_access_role_permission()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
role_tenant_id UUID;
    permission_scope
VARCHAR(12);
BEGIN
SELECT tenant_id
INTO role_tenant_id
FROM access_roles
WHERE id = NEW.role_id;

SELECT scope
INTO permission_scope
FROM access_permissions
WHERE code = NEW.permission_code;

IF
role_tenant_id IS NULL
       AND permission_scope <> 'PLATFORM' THEN
        RAISE EXCEPTION
            'Papel global não pode receber permissão TENANT';
END IF;

    IF
role_tenant_id IS NOT NULL
       AND permission_scope <> 'TENANT' THEN
        RAISE EXCEPTION
            'Papel TENANT não pode receber permissão PLATFORM';
END IF;

RETURN NEW;
END;
$$;

CREATE TRIGGER trg_validate_access_role_permission
    BEFORE INSERT OR
UPDATE
    ON access_role_permissions
    FOR EACH ROW
    EXECUTE FUNCTION validate_access_role_permission();