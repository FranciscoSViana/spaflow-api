package com.spaflow.access.application.port.in;

import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

public interface AccessQueryUseCase {

    UserPage findPlatformUsers(
            Authentication authentication,
            int page,
            int size
    );

    UserPage findTenantUsers(
            Authentication authentication,
            UUID tenantId,
            int page,
            int size
    );

    List<RoleSummary> findPlatformRoles(
            Authentication authentication
    );

    List<RoleSummary> findTenantRoles(
            Authentication authentication,
            UUID tenantId
    );

    List<PermissionSummary> findPlatformPermissions(
            Authentication authentication
    );

    List<PermissionSummary> findTenantPermissions(
            Authentication authentication,
            UUID tenantId
    );
}
