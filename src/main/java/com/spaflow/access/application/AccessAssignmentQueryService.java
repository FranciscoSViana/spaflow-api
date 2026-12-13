package com.spaflow.access.application;

import com.spaflow.access.application.exception.AccessResourceNotFoundException;
import com.spaflow.access.application.port.in.AccessAssignmentQueryUseCase;
import com.spaflow.access.application.port.out.AccessAssignmentQueryPort;
import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.domain.model.AccessAssignmentModels.RolePermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserPermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserRoles;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class AccessAssignmentQueryService
        implements AccessAssignmentQueryUseCase {

    private static final String PLATFORM_ROLES_MANAGE =
            "platform.roles.manage";

    private final AccessQueryAuthorizationPort authorization;

    private final AccessAssignmentQueryPort queryPort;

    public AccessAssignmentQueryService(
            AccessQueryAuthorizationPort authorization,
            AccessAssignmentQueryPort queryPort
    ) {

        this.authorization = authorization;
        this.queryPort = queryPort;
    }

    @Override
    public RolePermissions findPlatformRolePermissions(
            Authentication authentication,
            UUID roleId
    ) {

        authorization.requirePlatformOwner(
                authentication,
                PLATFORM_ROLES_MANAGE
        );

        if (roleId == null
                || !queryPort.platformRoleExists(roleId)) {

            throw new AccessResourceNotFoundException();
        }

        return new RolePermissions(
                null,
                roleId,
                queryPort.findPlatformRolePermissions(
                        roleId
                )
        );
    }

    @Override
    public RolePermissions findTenantRolePermissions(
            Authentication authentication,
            UUID tenantId,
            UUID roleId
    ) {

        authorization.requireTenantOwner(
                authentication,
                tenantId
        );

        if (roleId == null
                || !queryPort.tenantRoleExists(
                tenantId,
                roleId
        )) {

            throw new AccessResourceNotFoundException();
        }

        return new RolePermissions(
                tenantId,
                roleId,
                queryPort.findTenantRolePermissions(
                        tenantId,
                        roleId
                )
        );
    }

    @Override
    public UserRoles findTenantUserRoles(
            Authentication authentication,
            UUID tenantId,
            UUID userId
    ) {

        requireTenantMembership(
                authentication,
                tenantId,
                userId
        );

        return new UserRoles(
                tenantId,
                userId,
                queryPort.findTenantUserRoles(
                        tenantId,
                        userId
                )
        );
    }

    @Override
    public UserPermissions findTenantUserPermissions(
            Authentication authentication,
            UUID tenantId,
            UUID userId
    ) {

        requireTenantMembership(
                authentication,
                tenantId,
                userId
        );

        return new UserPermissions(
                tenantId,
                userId,
                queryPort.findAssignedTenantPermissions(
                        tenantId,
                        userId
                ),
                queryPort.findTenantUserOverrides(
                        tenantId,
                        userId
                )
        );
    }

    private void requireTenantMembership(
            Authentication authentication,
            UUID tenantId,
            UUID userId
    ) {

        authorization.requireTenantOwner(
                authentication,
                tenantId
        );

        if (userId == null
                || !queryPort.tenantMembershipExists(
                tenantId,
                userId
        )) {

            throw new AccessResourceNotFoundException();
        }
    }
}
