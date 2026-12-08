package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Repository
public class JdbcTenantAccessProvisioningAdapter
        implements TenantAccessProvisioningPort {

    private final JdbcTemplate jdbcTemplate;

    private static final List<String> MANAGER_PERMISSIONS = List.of(
            "tenant.customers.create",
            "tenant.customers.read",
            "tenant.customers.update",
            "tenant.bookings.create",
            "tenant.bookings.read",
            "tenant.bookings.manage",
            "tenant.availability.read",
            "tenant.availability.manage",
            "tenant.professionals.read",
            "tenant.professionals.manage",
            "tenant.services.read",
            "tenant.services.manage",
            "tenant.finance.read",
            "tenant.finance.expense.create",
            "tenant.reports.read",
            "tenant.users.read",
            "tenant.settings.read"
    );

    private static final List<String> STAFF_PERMISSIONS = List.of(
            "tenant.customers.create",
            "tenant.customers.read",
            "tenant.bookings.create",
            "tenant.bookings.read",
            "tenant.availability.read",
            "tenant.professionals.read",
            "tenant.services.read",
            "tenant.settings.read"
    );

    public JdbcTenantAccessProvisioningAdapter(
            JdbcTemplate jdbcTemplate
    ) {

        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void provision(UUID tenantId) {

        jdbcTemplate.queryForObject(
                """
                        SELECT id
                        FROM tenants
                        WHERE id = ?
                        FOR UPDATE
                        """,
                UUID.class,
                tenantId
        );

        ensureRole(
                tenantId,
                "TENANT_OWNER",
                "Proprietário do estabelecimento"
        );

        ensureRole(
                tenantId,
                "TENANT_ADMIN",
                "Administrador do estabelecimento"
        );

        ensureRole(
                tenantId,
                "TENANT_MANAGER",
                "Gerente do estabelecimento"
        );

        ensureRole(
                tenantId,
                "TENANT_STAFF",
                "Colaborador do estabelecimento"
        );

        assignAdminPermissions(tenantId);

        assignPermissions(
                tenantId,
                "TENANT_MANAGER",
                MANAGER_PERMISSIONS
        );

        assignPermissions(
                tenantId,
                "TENANT_STAFF",
                STAFF_PERMISSIONS
        );
    }

    private void ensureRole(
            UUID tenantId,
            String code,
            String displayName
    ) {

        jdbcTemplate.update(
                """
                        INSERT INTO access_roles (
                            id,
                            tenant_id,
                            code,
                            display_name,
                            system_role,
                            protected_role,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, TRUE, TRUE, NOW())
                        ON CONFLICT DO NOTHING
                        """,
                UUID.randomUUID(),
                tenantId,
                code,
                displayName
        );
    }

    private void assignAdminPermissions(UUID tenantId) {

        jdbcTemplate.update(
                """
                        INSERT INTO access_role_permissions (
                            role_id,
                            permission_code
                        )
                        SELECT r.id, p.code
                        FROM access_roles r
                        CROSS JOIN access_permissions p
                        WHERE r.tenant_id = ?
                          AND r.code = 'TENANT_ADMIN'
                          AND p.scope = 'TENANT'
                          AND p.code NOT IN (
                              'tenant.roles.manage',
                              'tenant.finance.payment.execute',
                              'tenant.finance.refund.execute',
                              'tenant.finance.expense.reversal.execute'
                          )
                        ON CONFLICT DO NOTHING
                        """,
                tenantId
        );
    }

    private void assignPermissions(
            UUID tenantId,
            String roleCode,
            List<String> permissionCodes
    ) {

        String sql = """
                INSERT INTO access_role_permissions (
                    role_id,
                    permission_code
                )
                SELECT r.id, p.code
                FROM access_roles r
                JOIN access_permissions p
                    ON p.code = ?
                   AND p.scope = 'TENANT'
                WHERE r.tenant_id = ?
                  AND r.code = ?
                ON CONFLICT DO NOTHING
                """;

        for (String permissionCode : permissionCodes) {

            jdbcTemplate.update(
                    sql,
                    permissionCode,
                    tenantId,
                    roleCode
            );
        }

        validatePermissions(
                tenantId,
                roleCode,
                permissionCodes
        );
    }

    private void validatePermissions(
            UUID tenantId,
            String roleCode,
            List<String> expected
    ) {

        List<String> actual = jdbcTemplate.queryForList(
                """
                        SELECT arp.permission_code
                        FROM access_roles r
                        JOIN access_role_permissions arp
                            ON arp.role_id = r.id
                        WHERE r.tenant_id = ?
                          AND r.code = ?
                        """,
                String.class,
                tenantId,
                roleCode
        );

        if (!actual.containsAll(expected)) {

            throw new IllegalStateException(
                    "Falha no provisionamento RBAC do papel: "
                            + roleCode
            );
        }
    }
}
