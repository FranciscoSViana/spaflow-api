package com.spaflow.access.application.port.out;

import com.spaflow.access.domain.model.AccessAssignmentModels.PermissionOverride;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;

import java.util.List;
import java.util.UUID;

public interface AccessAssignmentQueryPort {

    boolean platformRoleExists(UUID roleId);

    boolean tenantRoleExists(
            UUID tenantId,
            UUID roleId
    );

    boolean tenantMembershipExists(
            UUID tenantId,
            UUID userId
    );

    List<PermissionSummary> findPlatformRolePermissions(
            UUID roleId
    );

    List<PermissionSummary> findTenantRolePermissions(
            UUID tenantId,
            UUID roleId
    );

    List<RoleSummary> findTenantUserRoles(
            UUID tenantId,
            UUID userId
    );

    List<PermissionSummary> findAssignedTenantPermissions(
            UUID tenantId,
            UUID userId
    );

    List<PermissionOverride> findTenantUserOverrides(
            UUID tenantId,
            UUID userId
    );
}
