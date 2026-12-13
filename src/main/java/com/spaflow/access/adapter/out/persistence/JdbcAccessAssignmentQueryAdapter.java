package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.AccessAssignmentQueryPort;
import com.spaflow.access.domain.model.AccessAssignmentModels.PermissionEffect;
import com.spaflow.access.domain.model.AccessAssignmentModels.PermissionOverride;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class JdbcAccessAssignmentQueryAdapter
        implements AccessAssignmentQueryPort {

    private static final RowMapper<PermissionSummary>
            PERMISSION_MAPPER = (rs, rowNum) ->
            new PermissionSummary(
                    rs.getString("code"),
                    rs.getString("description"),
                    PermissionScope.valueOf(
                            rs.getString("scope")
                    )
            );

    private static final RowMapper<RoleSummary>
            ROLE_MAPPER = (rs, rowNum) ->
            new RoleSummary(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("display_name"),
                    rs.getBoolean("system_role"),
                    rs.getBoolean("protected_role")
            );

    private static final RowMapper<PermissionOverride>
            OVERRIDE_MAPPER = (rs, rowNum) ->
            new PermissionOverride(
                    rs.getString("permission_code"),
                    rs.getString("description"),
                    PermissionEffect.valueOf(
                            rs.getString("effect")
                    )
            );

    private final JdbcTemplate jdbc;

    public JdbcAccessAssignmentQueryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean platformRoleExists(UUID roleId) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_roles
                                    WHERE id = ?
                                      AND tenant_id IS NULL
                                )
                                """,
                        Boolean.class,
                        roleId
                )
        );
    }

    @Override
    public boolean tenantRoleExists(
            UUID tenantId,
            UUID roleId
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_roles
                                    WHERE tenant_id = ?
                                      AND id = ?
                                )
                                """,
                        Boolean.class,
                        tenantId,
                        roleId
                )
        );
    }

    @Override
    public boolean tenantMembershipExists(
            UUID tenantId,
            UUID userId
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM tenant_memberships
                                    WHERE tenant_id = ?
                                      AND user_id = ?
                                )
                                """,
                        Boolean.class,
                        tenantId,
                        userId
                )
        );
    }

    @Override
    public List<PermissionSummary> findPlatformRolePermissions(
            UUID roleId
    ) {

        return jdbc.query(
                """
                        SELECT
                            p.code,
                            p.description,
                            p.scope
                        FROM access_role_permissions rp
                        JOIN access_roles r
                          ON r.id = rp.role_id
                        JOIN access_permissions p
                          ON p.code = rp.permission_code
                        WHERE r.id = ?
                          AND r.tenant_id IS NULL
                          AND p.scope = 'PLATFORM'
                        ORDER BY p.code
                        """,
                PERMISSION_MAPPER,
                roleId
        );
    }

    @Override
    public List<PermissionSummary> findTenantRolePermissions(
            UUID tenantId,
            UUID roleId
    ) {

        return jdbc.query(
                """
                        SELECT
                            p.code,
                            p.description,
                            p.scope
                        FROM access_role_permissions rp
                        JOIN access_roles r
                          ON r.id = rp.role_id
                        JOIN access_permissions p
                          ON p.code = rp.permission_code
                        WHERE r.tenant_id = ?
                          AND r.id = ?
                          AND p.scope = 'TENANT'
                        ORDER BY p.code
                        """,
                PERMISSION_MAPPER,
                tenantId,
                roleId
        );
    }

    @Override
    public List<RoleSummary> findTenantUserRoles(
            UUID tenantId,
            UUID userId
    ) {

        return jdbc.query(
                """
                        SELECT
                            r.id,
                            r.tenant_id,
                            r.code,
                            r.display_name,
                            r.system_role,
                            r.protected_role
                        FROM tenant_access_assignments a
                        JOIN tenant_memberships m
                          ON m.tenant_id = a.tenant_id
                         AND m.user_id = a.user_id
                        JOIN access_roles r
                          ON r.id = a.role_id
                         AND r.tenant_id = a.tenant_id
                        WHERE a.tenant_id = ?
                          AND a.user_id = ?
                        ORDER BY
                            r.protected_role DESC,
                            r.system_role DESC,
                            r.code
                        """,
                ROLE_MAPPER,
                tenantId,
                userId
        );
    }

    @Override
    public List<PermissionSummary> findAssignedTenantPermissions(
            UUID tenantId,
            UUID userId
    ) {

        return jdbc.query(
                """
                        SELECT DISTINCT
                            p.code,
                            p.description,
                            p.scope
                        FROM tenant_access_assignments a
                        JOIN tenant_memberships m
                          ON m.tenant_id = a.tenant_id
                         AND m.user_id = a.user_id
                        JOIN access_roles r
                          ON r.id = a.role_id
                         AND r.tenant_id = a.tenant_id
                        JOIN access_role_permissions rp
                          ON rp.role_id = r.id
                        JOIN access_permissions p
                          ON p.code = rp.permission_code
                        WHERE a.tenant_id = ?
                          AND a.user_id = ?
                          AND p.scope = 'TENANT'
                        ORDER BY p.code
                        """,
                PERMISSION_MAPPER,
                tenantId,
                userId
        );
    }

    @Override
    public List<PermissionOverride> findTenantUserOverrides(
            UUID tenantId,
            UUID userId
    ) {

        return jdbc.query(
                """
                        SELECT
                            o.permission_code,
                            p.description,
                            o.effect
                        FROM access_user_overrides o
                        JOIN tenant_memberships m
                          ON m.tenant_id = o.tenant_id
                         AND m.user_id = o.user_id
                        JOIN access_permissions p
                          ON p.code = o.permission_code
                        WHERE o.tenant_id = ?
                          AND o.user_id = ?
                          AND p.scope = 'TENANT'
                        ORDER BY o.permission_code
                        """,
                OVERRIDE_MAPPER,
                tenantId,
                userId
        );
    }
}
