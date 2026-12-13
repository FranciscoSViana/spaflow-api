package com.spaflow.access.application.port.out;

import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;

import java.util.List;
import java.util.UUID;

public interface AccessQueryPort {

    boolean isActiveTenantOwner(
            UUID tenantId,
            UUID userId
    );

    UserPage findPlatformUsers(
            int page,
            int size
    );

    UserPage findTenantUsers(
            UUID tenantId,
            int page,
            int size
    );

    List<RoleSummary> findPlatformRoles();

    List<RoleSummary> findTenantRoles(
            UUID tenantId
    );

    List<PermissionSummary> findPermissions(
            PermissionScope scope
    );
}
