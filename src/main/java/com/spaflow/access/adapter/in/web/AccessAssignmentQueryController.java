package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.AccessAssignmentQueryUseCase;
import com.spaflow.access.domain.model.AccessAssignmentModels.RolePermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserPermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserRoles;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access")
public class AccessAssignmentQueryController {

    private final AccessAssignmentQueryUseCase useCase;

    public AccessAssignmentQueryController(
            AccessAssignmentQueryUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping("/platform/roles/{roleId}/permissions")
    public ResponseEntity<RolePermissions>
    findPlatformRolePermissions(
            Authentication authentication,
            @PathVariable UUID roleId
    ) {

        return response(
                useCase.findPlatformRolePermissions(
                        authentication,
                        roleId
                )
        );
    }

    @GetMapping(
            "/tenants/{tenantId}/roles/{roleId}/permissions"
    )
    public ResponseEntity<RolePermissions>
    findTenantRolePermissions(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID roleId
    ) {

        return response(
                useCase.findTenantRolePermissions(
                        authentication,
                        tenantId,
                        roleId
                )
        );
    }

    @GetMapping(
            "/tenants/{tenantId}/users/{userId}/roles"
    )
    public ResponseEntity<UserRoles>
    findTenantUserRoles(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID userId
    ) {

        return response(
                useCase.findTenantUserRoles(
                        authentication,
                        tenantId,
                        userId
                )
        );
    }

    @GetMapping(
            "/tenants/{tenantId}/users/{userId}/permissions"
    )
    public ResponseEntity<UserPermissions>
    findTenantUserPermissions(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID userId
    ) {

        return response(
                useCase.findTenantUserPermissions(
                        authentication,
                        tenantId,
                        userId
                )
        );
    }

    private <T> ResponseEntity<T> response(T body) {

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
