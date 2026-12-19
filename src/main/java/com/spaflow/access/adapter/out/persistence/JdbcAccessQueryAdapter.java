package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.AccessQueryPort;
import com.spaflow.access.domain.model.AccessQueryModels.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public class JdbcAccessQueryAdapter implements AccessQueryPort {

    private static final RowMapper<UserSummary> USER_MAPPER =
            (rs, rowNum) -> new UserSummary(
                    rs.getObject("id", UUID.class),
                    rs.getString("full_name"),
                    rs.getString("email"),
                    rs.getString("user_status"),
                    rs.getBoolean("email_verified"),
                    rs.getString("membership_status"),
                    rs.getString("membership_role"),
                    rs.getString("record_number")
            );

    private static final RowMapper<RoleSummary> ROLE_MAPPER =
            (rs, rowNum) -> new RoleSummary(
                    rs.getObject("id", UUID.class),
                    rs.getObject("tenant_id", UUID.class),
                    rs.getString("code"),
                    rs.getString("display_name"),
                    rs.getBoolean("system_role"),
                    rs.getBoolean("protected_role")
            );

    private static final RowMapper<PermissionSummary> PERMISSION_MAPPER =
            (rs, rowNum) -> new PermissionSummary(
                    rs.getString("code"),
                    rs.getString("description"),
                    PermissionScope.valueOf(
                            rs.getString("scope")
                    )
            );

    private final JdbcTemplate jdbc;

    public JdbcAccessQueryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean isActiveTenantOwner(
            UUID tenantId,
            UUID userId
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM tenant_memberships m
                                    JOIN users u
                                      ON u.id = m.user_id
                                    JOIN tenants t
                                      ON t.id = m.tenant_id
                                    WHERE m.tenant_id = ?
                                      AND m.user_id = ?
                                      AND m.status = 'ACTIVE'
                                      AND m.role = 'TENANT_OWNER'
                                      AND u.status = 'ACTIVE'
                                      AND t.status IN ('ACTIVE', 'TRIAL')
                                )
                                """,
                        Boolean.class,
                        tenantId,
                        userId
                )
        );
    }

    @Override
    public UserPage findPlatformUsers(
            int page,
            int size
    ) {

        Long total = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM platform_access_memberships m
                        JOIN users u
                          ON u.id = m.user_id
                        JOIN access_roles r
                          ON r.id = m.role_id
                         AND r.tenant_id IS NULL
                        """,
                Long.class
        );

        List<UserSummary> content = jdbc.query(
                """
                        SELECT
                            u.id,
                            u.record_number,
                            u.full_name,
                            u.email,
                            u.status AS user_status,
                            (u.email_verified_at IS NOT NULL)
                                AS email_verified,
                            m.status AS membership_status,
                            r.code AS membership_role
                        FROM platform_access_memberships m
                        JOIN users u
                          ON u.id = m.user_id
                        JOIN access_roles r
                          ON r.id = m.role_id
                         AND r.tenant_id IS NULL
                        ORDER BY lower(u.full_name), u.id
                        LIMIT ?
                        OFFSET ?
                        """,
                USER_MAPPER,
                size,
                offset(page, size)
        );

        return UserPage.of(
                content,
                page,
                size,
                total == null ? 0L : total
        );
    }

    @Override
    public UserPage findTenantUsers(
            UUID tenantId,
            int page,
            int size
    ) {

        Long total = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM tenant_memberships m
                        JOIN users u
                          ON u.id = m.user_id
                        WHERE m.tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        List<UserSummary> content = jdbc.query(
                """
                        SELECT
                            u.id,
                            m.record_number,
                            u.full_name,
                            u.email,
                            u.status AS user_status,
                            (u.email_verified_at IS NOT NULL)
                                AS email_verified,
                            m.status AS membership_status,
                            m.role AS membership_role
                        FROM tenant_memberships m
                        JOIN users u
                          ON u.id = m.user_id
                        WHERE m.tenant_id = ?
                        ORDER BY lower(u.full_name), u.id
                        LIMIT ?
                        OFFSET ?
                        """,
                USER_MAPPER,
                tenantId,
                size,
                offset(page, size)
        );

        return UserPage.of(
                content,
                page,
                size,
                total == null ? 0L : total
        );
    }

    @Override
    public List<RoleSummary> findPlatformRoles() {

        return jdbc.query(
                """
                        SELECT
                            id,
                            tenant_id,
                            code,
                            display_name,
                            system_role,
                            protected_role
                        FROM access_roles
                        WHERE tenant_id IS NULL
                        ORDER BY protected_role DESC,
                                 system_role DESC,
                                 code
                        """,
                ROLE_MAPPER
        );
    }

    @Override
    public List<RoleSummary> findTenantRoles(
            UUID tenantId
    ) {

        return jdbc.query(
                """
                        SELECT
                            id,
                            tenant_id,
                            code,
                            display_name,
                            system_role,
                            protected_role
                        FROM access_roles
                        WHERE tenant_id = ?
                        ORDER BY protected_role DESC,
                                 system_role DESC,
                                 code
                        """,
                ROLE_MAPPER,
                tenantId
        );
    }

    @Override
    public List<PermissionSummary> findPermissions(
            PermissionScope scope
    ) {

        return jdbc.query(
                """
                        SELECT
                            code,
                            description,
                            scope
                        FROM access_permissions
                        WHERE scope = ?
                        ORDER BY code
                        """,
                PERMISSION_MAPPER,
                scope.name()
        );
    }

    private long offset(
            int page,
            int size
    ) {

        return (long) page * size;
    }
}
