package com.spaflow.access.application.port.in;

import com.spaflow.access.domain.model.AccessAssignmentModels.RolePermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserPermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserRoles;
import org.springframework.security.core.Authentication;

import java.util.UUID;

public interface AccessAssignmentQueryUseCase {

    RolePermissions findPlatformRolePermissions(
            Authentication authentication,
            UUID roleId
    );

    RolePermissions findTenantRolePermissions(
            Authentication authentication,
            UUID tenantId,
            UUID roleId
    );

    UserRoles findTenantUserRoles(
            Authentication authentication,
            UUID tenantId,
            UUID userId
    );

    UserPermissions findTenantUserPermissions(
            Authentication authentication,
            UUID tenantId,
            UUID userId
    );
}
