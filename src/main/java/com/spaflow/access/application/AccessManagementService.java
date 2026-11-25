package com.spaflow.access.application;

import com.spaflow.shared.security.PermissionAuthorizationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

@Service
public class AccessManagementService {

    private final JdbcTemplate jdbc;
    private final PermissionAuthorizationService authorization;

    public AccessManagementService(
            JdbcTemplate jdbc,
            PermissionAuthorizationService authorization
    ) {
        this.jdbc = jdbc;
        this.authorization = authorization;
    }

    private UUID actor(Authentication authentication) {

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()) {
            throw new AccessDeniedException(
                    "Autenticação exigida"
            );
        }

        try {
            return UUID.fromString(
                    token.getToken().getSubject()
            );
        } catch (RuntimeException exception) {
            throw new AccessDeniedException(
                    "Identidade inválida"
            );
        }
    }

    private boolean platformOwner(UUID userId) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM platform_access_memberships m
                                    JOIN access_roles r
                                      ON r.id = m.role_id
                                     AND r.tenant_id IS NULL
                                    JOIN users u
                                      ON u.id = m.user_id
                                    WHERE m.user_id = ?
                                      AND m.status = 'ACTIVE'
                                      AND r.code = 'PLATFORM_OWNER'
                                      AND u.status = 'ACTIVE'
                                )
                                """,
                        Boolean.class,
                        userId
                )
        );
    }

    private void requireTenantOwner(
            Authentication authentication,
            UUID tenantId
    ) {

        UUID userId = actor(authentication);

        if (platformOwner(userId)
                && authorization.can(
                authentication,
                "tenant.roles.manage",
                tenantId
        )) {
            return;
        }

        boolean owner = Boolean.TRUE.equals(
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

        if (!owner || !authorization.can(
                authentication,
                "tenant.roles.manage",
                tenantId
        )) {
            throw new AccessDeniedException(
                    "Somente o proprietário pode alterar acessos"
            );
        }
    }

    @Transactional
    public UUID createTenantRole(
            Authentication authentication,
            UUID tenantId,
            String code,
            String name
    ) {

        requireTenantOwner(authentication, tenantId);

        String normalized = code == null
                ? ""
                : code.trim().toUpperCase(Locale.ROOT);

        if (!normalized.matches("[A-Z][A-Z0-9_]{1,79}")
                || name == null
                || name.isBlank()
                || name.length() > 120) {
            throw new IllegalArgumentException(
                    "Código ou nome inválido"
            );
        }

        UUID roleId = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO access_roles (
                            id,
                            tenant_id,
                            code,
                            display_name
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                roleId,
                tenantId,
                normalized,
                name.trim()
        );

        audit(
                actor(authentication),
                null,
                tenantId,
                "ROLE_CREATED",
                "roleId",
                roleId.toString()
        );

        return roleId;
    }

    @Transactional
    public void setRolePermission(
            Authentication authentication,
            UUID tenantId,
            UUID roleId,
            String permission,
            boolean enabled
    ) {

        requireTenantOwner(authentication, tenantId);

        boolean editable = Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_roles
                                    WHERE id = ?
                                      AND tenant_id = ?
                                      AND protected_role = false
                                      AND system_role = false
                                )
                                """,
                        Boolean.class,
                        roleId,
                        tenantId
                )
        );

        if (!editable) {
            throw new AccessDeniedException(
                    "Papel protegido ou não personalizável"
            );
        }

        boolean valid = Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_permissions
                                    WHERE code = ?
                                      AND scope = 'TENANT'
                                )
                                """,
                        Boolean.class,
                        permission
                )
        );

        if (!valid) {
            throw new IllegalArgumentException(
                    "Permissão inválida para tenant"
            );
        }

        if (enabled) {
            jdbc.update(
                    """
                            INSERT INTO access_role_permissions (
                                role_id,
                                permission_code
                            )
                            VALUES (?, ?)
                            ON CONFLICT DO NOTHING
                            """,
                    roleId,
                    permission
            );
        } else {
            jdbc.update(
                    """
                            DELETE FROM access_role_permissions
                            WHERE role_id = ?
                              AND permission_code = ?
                            """,
                    roleId,
                    permission
            );
        }

        audit(
                actor(authentication),
                null,
                tenantId,
                enabled
                        ? "ROLE_PERMISSION_GRANTED"
                        : "ROLE_PERMISSION_REVOKED",
                "permission",
                permission
        );
    }

    @Transactional
    public void assignTenantRole(
            Authentication authentication,
            UUID tenantId,
            UUID userId,
            UUID roleId
    ) {
        requireTenantOwner(authentication, tenantId);

        UUID actorId = actor(authentication);

        boolean member = Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM tenant_memberships
                                    WHERE tenant_id = ?
                                      AND user_id = ?
                                      AND status = 'ACTIVE'
                                )
                                """,
                        Boolean.class,
                        tenantId,
                        userId
                )
        );

        if (!member) {
            throw new AccessDeniedException(
                    "Usuário não pertence ao estabelecimento"
            );
        }

        String roleCode = jdbc.query(
                """
                        SELECT code
                        FROM access_roles
                        WHERE id = ?
                          AND tenant_id = ?
                        """,
                rs -> rs.next()
                        ? rs.getString("code")
                        : null,
                roleId,
                tenantId
        );

        if (roleCode == null) {
            throw new AccessDeniedException(
                    "Papel não pertence ao estabelecimento"
            );
        }

        if ("TENANT_OWNER".equals(roleCode)) {
            throw new AccessDeniedException(
                    "O papel TENANT_OWNER não pode ser atribuído por esta operação"
            );
        }

        jdbc.update(
                """
                        INSERT INTO tenant_access_assignments (
                            tenant_id,
                            user_id,
                            role_id
                        )
                        VALUES (?, ?, ?)
                        ON CONFLICT DO NOTHING
                        """,
                tenantId,
                userId,
                roleId
        );

        audit(
                actorId,
                userId,
                tenantId,
                "ROLE_ASSIGNED",
                "roleId",
                roleId.toString()
        );
    }

    @Transactional
    public void revokeTenantRole(
            Authentication authentication,
            UUID tenantId,
            UUID userId,
            UUID roleId
    ) {
        requireTenantOwner(authentication, tenantId);

        int deleted = jdbc.update(
                """
                        DELETE FROM tenant_access_assignments a
                        USING access_roles r
                        WHERE a.role_id = r.id
                          AND a.tenant_id = ?
                          AND a.user_id = ?
                          AND a.role_id = ?
                          AND r.tenant_id = ?
                          AND r.code <> 'TENANT_OWNER'
                        """,
                tenantId,
                userId,
                roleId,
                tenantId
        );

        if (deleted > 0) {
            audit(
                    actor(authentication),
                    userId,
                    tenantId,
                    "ROLE_REVOKED",
                    "roleId",
                    roleId.toString()
            );
        }
    }

    @Transactional
    public void setTenantOverride(
            Authentication authentication,
            UUID tenantId,
            UUID userId,
            String permission,
            String effect
    ) {

        requireTenantOwner(authentication, tenantId);

        if (!"ALLOW".equals(effect)
                && !"DENY".equals(effect)) {
            throw new IllegalArgumentException(
                    "Efeito inválido"
            );
        }

        boolean valid = Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM tenant_memberships m
                                    JOIN access_permissions p
                                      ON p.code = ?
                                     AND p.scope = 'TENANT'
                                    WHERE m.tenant_id = ?
                                      AND m.user_id = ?
                                      AND m.status = 'ACTIVE'
                                      AND m.role <> 'TENANT_OWNER'
                                )
                                """,
                        Boolean.class,
                        permission,
                        tenantId,
                        userId
                )
        );

        if (!valid) {
            throw new AccessDeniedException(
                    "Permissão ou usuário inválido"
            );
        }

        jdbc.update(
                """
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect,
                            granted_by
                        )
                        VALUES (?, ?, ?, ?, ?)
                        ON CONFLICT (
                            user_id,
                            tenant_id,
                            permission_code
                        )
                        WHERE tenant_id IS NOT NULL
                        DO UPDATE SET
                            effect = EXCLUDED.effect,
                            granted_by = EXCLUDED.granted_by,
                            created_at = now()
                        """,
                userId,
                tenantId,
                permission,
                effect,
                actor(authentication)
        );

        audit(
                actor(authentication),
                userId,
                tenantId,
                "USER_PERMISSION_" + effect,
                "permission",
                permission
        );
    }

    @Transactional
    public void assignPlatformRole(
            Authentication authentication,
            UUID userId,
            UUID roleId
    ) {

        UUID currentUser = actor(authentication);

        if (!platformOwner(currentUser)) {
            throw new AccessDeniedException(
                    "Somente proprietário global"
            );
        }

        boolean valid = Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_roles
                                    WHERE id = ?
                                      AND tenant_id IS NULL
                                      AND protected_role = false
                                )
                                """,
                        Boolean.class,
                        roleId
                )
        );

        if (!valid || currentUser.equals(userId)) {
            throw new AccessDeniedException(
                    "Atribuição não permitida"
            );
        }

        jdbc.update(
                """
                        INSERT INTO platform_access_memberships (
                            user_id,
                            role_id
                        )
                        VALUES (?, ?)
                        ON CONFLICT (user_id)
                        DO UPDATE SET
                            role_id = EXCLUDED.role_id,
                            status = 'ACTIVE',
                            updated_at = now()
                        """,
                userId,
                roleId
        );

        audit(
                currentUser,
                userId,
                null,
                "PLATFORM_ROLE_ASSIGNED",
                "roleId",
                roleId.toString()
        );
    }

    private void audit(
            UUID actor,
            UUID target,
            UUID tenant,
            String action,
            String key,
            String value
    ) {

        jdbc.update(
                """
                        INSERT INTO access_audit_events (
                            actor_user_id,
                            target_user_id,
                            tenant_id,
                            action,
                            details
                        )
                        VALUES (
                            ?, ?, ?, ?,
                            jsonb_build_object(?, ?)
                        )
                        """,
                actor,
                target,
                tenant,
                action,
                key,
                value
        );
    }
}
