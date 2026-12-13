package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.AccessQueryUseCase;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access")
public class AccessQueryController {

    private final AccessQueryUseCase useCase;

    public AccessQueryController(
            AccessQueryUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping("/platform/users")
    public ResponseEntity<UserPage> findPlatformUsers(
            Authentication authentication,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return response(
                useCase.findPlatformUsers(
                        authentication,
                        page,
                        size
                )
        );
    }

    @GetMapping("/tenants/{tenantId}/users")
    public ResponseEntity<UserPage> findTenantUsers(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return response(
                useCase.findTenantUsers(
                        authentication,
                        tenantId,
                        page,
                        size
                )
        );
    }

    @GetMapping("/platform/roles")
    public ResponseEntity<List<RoleSummary>> findPlatformRoles(
            Authentication authentication
    ) {

        return response(
                useCase.findPlatformRoles(
                        authentication
                )
        );
    }

    @GetMapping("/tenants/{tenantId}/roles")
    public ResponseEntity<List<RoleSummary>> findTenantRoles(
            Authentication authentication,
            @PathVariable UUID tenantId
    ) {

        return response(
                useCase.findTenantRoles(
                        authentication,
                        tenantId
                )
        );
    }

    @GetMapping("/platform/permissions")
    public ResponseEntity<List<PermissionSummary>> findPlatformPermissions(
            Authentication authentication
    ) {

        return response(
                useCase.findPlatformPermissions(
                        authentication
                )
        );
    }

    @GetMapping("/tenants/{tenantId}/permissions")
    public ResponseEntity<List<PermissionSummary>> findTenantPermissions(
            Authentication authentication,
            @PathVariable UUID tenantId
    ) {

        return response(
                useCase.findTenantPermissions(
                        authentication,
                        tenantId
                )
        );
    }

    private <T> ResponseEntity<T> response(
            T body
    ) {

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
