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
        UUID userId = authenticatedUser(authentication);

        if (userId == null
                || permission == null
                || permission.isBlank()) {
            return false;
        }

        // Usuário precisa continuar ativo no banco.
        boolean activeUser = users.findById(userId)
                .map(user -> user.canAuthenticate())
                .orElse(false);

        if (!activeUser) {
            return false;
        }

        // A permissão precisa existir no catálogo.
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

        // Permissões globais.
        if ("PLATFORM".equals(scope)) {

            if (tenantId != null) {
                return false;
            }

            String role = activePlatformRole(userId);

            if ("PLATFORM_OWNER".equals(role)) {
                return true;
            }

            if (role == null
                    || isDenied(userId, null, permission)) {
                return false;
            }

            return isAllowed(userId, null, permission)
                    || platformRoleGrants(userId, permission);
        }

        // Permissões de estabelecimentos.
        if (!"TENANT".equals(scope) || tenantId == null) {
            return false;
        }

        // O estabelecimento precisa estar operacional.
        boolean operationalTenant = tenants.findById(tenantId)
                .map(tenant -> tenant.canOperate())
                .orElse(false);

        if (!operationalTenant) {
            return false;
        }

        String platformRole = activePlatformRole(userId);

        // Proprietário da plataforma:
        // acesso administrativo a qualquer spa operacional.
        if ("PLATFORM_OWNER".equals(platformRole)) {
            return true;
        }

        // Associação normal exige que o JWT corresponda
        // ao estabelecimento solicitado.
        boolean jwtTenantMatches =
                authentication instanceof JwtAuthenticationToken token
                        && tenantId.toString().equals(
                        token.getToken()
                                .getClaimAsString("tenant_id")
                );

        boolean activeMembership =
                jwtTenantMatches
                        && exists(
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

        // Suporte global pode receber acesso temporário.
        boolean assisted =
                platformRole != null
                        && exists(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_support_grants
                                    WHERE tenant_id = ?
                                      AND user_id = ?
                                      AND revoked_at IS NULL
                                      AND expires_at > now()
                                )
                                """,
                        tenantId,
                        userId
                );

        if (!activeMembership && !assisted) {
            return false;
        }

        // Proprietário do estabelecimento:
        // controle administrativo completo do próprio spa.
        boolean tenantOwner =
                activeMembership
                        && exists(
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

        // Negação individual prevalece.
        if (isDenied(userId, tenantId, permission)) {
            return false;
        }

        // Concessão individual.
        if (isAllowed(userId, tenantId, permission)) {
            return true;
        }

        // Permissões herdadas dos cargos.
        return activeMembership
                && exists(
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

    private UUID authenticatedUser(
            Authentication authentication
    ) {
        if (!(authentication instanceof JwtAuthenticationToken token)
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

    private String activePlatformRole(UUID userId) {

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
