package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("permissionAuthorization")
public class PermissionAuthorizationService {

    private final JdbcTemplate jdbc;

    private final UserRepositoryPort users;

    private final TenantRepositoryPort tenants;

    public PermissionAuthorizationService(
            JdbcTemplate jdbc,
            UserRepositoryPort users,
            TenantRepositoryPort tenants
    ) {

        this.jdbc = jdbc;
        this.users = users;
        this.tenants = tenants;
    }

    @Transactional(readOnly = true)
    public boolean can(
            Authentication authentication,
            String permission,
            UUID tenantId
    ) {

        boolean platformContext =
                AuthenticationContextResolver
                        .isPlatform(authentication);

        boolean tenantContext =
                AuthenticationContextResolver
                        .isTenant(authentication);

        if (!platformContext && !tenantContext) {

            return false;
        }

        UUID userId = authenticatedUser(authentication);

        if (userId == null
                || permission == null
                || permission.isBlank()) {

            return false;
        }

        boolean activeUser = users.findById(userId)
                .map(user -> user.canAuthenticate())
                .orElse(false);

        if (!activeUser) {

            return false;
        }

        String scope = jdbc.query(
                """
                        SELECT scope
                        FROM access_permissions
                        WHERE code = ?
                        """,
                rs -> rs.next()
                        ? rs.getString(1)
                        : null,
                permission
        );

        if (scope == null) {

            return false;
        }

        if ("PLATFORM".equals(scope)) {

            if (!platformContext || tenantId != null) {

                return false;
            }

            return canAccessPlatform(
                    userId,
                    permission
            );
        }

        if (!"TENANT".equals(scope)
                || tenantId == null) {

            return false;
        }

        if (tenantContext
                && !matchesTenant(
                authentication,
                tenantId
        )) {

            return false;
        }

        boolean operationalTenant = tenants
                .findById(tenantId)
                .map(tenant -> tenant.canOperate())
                .orElse(false);

        if (!operationalTenant) {

            return false;
        }

        if (platformContext) {

            return canAccessTenantAsPlatform(
                    userId,
                    tenantId,
                    permission
            );
        }

        return canAccessTenantAsMember(
                userId,
                tenantId,
                permission
        );
    }

    private boolean canAccessPlatform(
            UUID userId,
            String permission
    ) {

        String role = activePlatformRole(userId);

        if ("PLATFORM_OWNER".equals(role)) {

            return true;
        }

        if (role == null
                || isDenied(userId, null, permission)) {

            return false;
        }

        return isAllowed(
                userId,
                null,
                permission
        ) || platformRoleGrants(
                userId,
                permission
        );
    }

    private boolean canAccessTenantAsPlatform(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        String platformRole =
                activePlatformRole(userId);

        if ("PLATFORM_OWNER".equals(platformRole)) {

            return true;
        }

        if (platformRole == null) {

            return false;
        }

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM access_support_grants g
                        
                            JOIN access_support_grant_permissions gp
                              ON gp.grant_id = g.id
                        
                            JOIN access_support_allowed_permissions ap
                              ON ap.permission_code = gp.permission_code
                        
                            JOIN access_permissions p
                              ON p.code = gp.permission_code
                        
                            JOIN users u
                              ON u.id = g.user_id
                        
                            JOIN tenants t
                              ON t.id = g.tenant_id
                        
                            JOIN platform_access_memberships m
                              ON m.user_id = g.user_id
                        
                            JOIN access_roles r
                              ON r.id = m.role_id
                             AND r.tenant_id IS NULL
                        
                            WHERE g.tenant_id = ?
                              AND g.user_id = ?
                              AND gp.permission_code = ?
                        
                              AND g.revoked_at IS NULL
                              AND g.expires_at > clock_timestamp()
                        
                              AND ap.enabled = TRUE
                              AND p.scope = 'TENANT'
                        
                              AND u.status = 'ACTIVE'
                              AND u.email_verified_at IS NOT NULL
                        
                              AND t.status IN ('ACTIVE', 'TRIAL')
                        
                              AND m.status = 'ACTIVE'
                              AND r.code <> 'PLATFORM_OWNER'
                        
                              AND NOT EXISTS (
                                  SELECT 1
                                  FROM access_user_overrides o
                                  WHERE o.user_id = g.user_id
                                    AND o.tenant_id = g.tenant_id
                                    AND o.permission_code =
                                        gp.permission_code
                                    AND o.effect = 'DENY'
                              )
                        )
                        """,
                tenantId,
                userId,
                permission
        );
    }

    private boolean canAccessTenantAsMember(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        boolean activeMembership = exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM tenant_memberships
                            WHERE tenant_id = ?
                              AND user_id = ?
                              AND status = 'ACTIVE'
                        )
                        """,
                tenantId,
                userId
        );

        if (!activeMembership) {

            return false;
        }

        boolean tenantOwner = exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM tenant_memberships
                            WHERE tenant_id = ?
                              AND user_id = ?
                              AND status = 'ACTIVE'
                              AND role = 'TENANT_OWNER'
                        )
                        """,
                tenantId,
                userId
        );

        if (tenantOwner) {

            return true;
        }

        if (isDenied(
                userId,
                tenantId,
                permission
        )) {

            return false;
        }

        if (isAllowed(
                userId,
                tenantId,
                permission
        )) {

            return true;
        }

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM tenant_access_assignments a
                        
                            JOIN access_roles r
                              ON r.id = a.role_id
                             AND r.tenant_id = a.tenant_id
                        
                            JOIN access_role_permissions rp
                              ON rp.role_id = r.id
                        
                            WHERE a.tenant_id = ?
                              AND a.user_id = ?
                              AND rp.permission_code = ?
                        )
                        """,
                tenantId,
                userId,
                permission
        );
    }

    private boolean matchesTenant(
            Authentication authentication,
            UUID tenantId
    ) {

        if (!(authentication
                instanceof JwtAuthenticationToken token)) {

            return false;
        }

        return tenantId.toString().equals(
                token.getToken()
                        .getClaimAsString("tenant_id")
        );
    }

    private UUID authenticatedUser(
            Authentication authentication
    ) {

        if (!(authentication
                instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()) {

            return null;
        }

        try {

            return UUID.fromString(
                    token.getToken().getSubject()
            );

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            return null;
        }
    }

    private String activePlatformRole(
            UUID userId
    ) {

        return jdbc.query(
                """
                        SELECT r.code
                        FROM platform_access_memberships m
                        
                        JOIN access_roles r
                          ON r.id = m.role_id
                         AND r.tenant_id IS NULL
                        
                        WHERE m.user_id = ?
                          AND m.status = 'ACTIVE'
                        """,
                rs -> rs.next()
                        ? rs.getString(1)
                        : null,
                userId
        );
    }

    private boolean platformRoleGrants(
            UUID userId,
            String permission
    ) {

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM platform_access_memberships m
                        
                            JOIN access_roles r
                              ON r.id = m.role_id
                             AND r.tenant_id IS NULL
                        
                            JOIN access_role_permissions rp
                              ON rp.role_id = r.id
                        
                            WHERE m.user_id = ?
                              AND m.status = 'ACTIVE'
                              AND rp.permission_code = ?
                        )
                        """,
                userId,
                permission
        );
    }

    private boolean isAllowed(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        return override(
                userId,
                tenantId,
                permission,
                "ALLOW"
        );
    }

    private boolean isDenied(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        return override(
                userId,
                tenantId,
                permission,
                "DENY"
        );
    }

    private boolean override(
            UUID userId,
            UUID tenantId,
            String permission,
            String effect
    ) {

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM access_user_overrides
                            WHERE user_id = ?
                              AND tenant_id IS NOT DISTINCT FROM ?
                              AND permission_code = ?
                              AND effect = ?
                        )
                        """,
                userId,
                tenantId,
                permission,
                effect
        );
    }

    private boolean exists(
            String sql,
            Object... arguments
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        sql,
                        Boolean.class,
                        arguments
                )
        );
    }
}
