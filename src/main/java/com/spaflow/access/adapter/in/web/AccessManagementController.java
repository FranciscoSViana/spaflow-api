package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.AccessManagementService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access")
public class AccessManagementController {

    private final AccessManagementService service;

    public AccessManagementController(
            AccessManagementService service
    ) {
        this.service = service;
    }

    public record CreateRole(
            @NotBlank String code,
            @NotBlank String name
    ) {
    }

    public record PermissionChange(
            @NotBlank String permission,
            boolean enabled
    ) {
    }

    public record OverrideRequest(
            @NotBlank String permission,
            @NotBlank String effect
    ) {
    }

    public record AssignRole(
            @NotNull UUID roleId
    ) {
    }

    @PostMapping("/tenants/{tenantId}/roles")
    public ResponseEntity<Map<String, UUID>> createRole(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateRole body
    ) {

        UUID roleId = service.createTenantRole(
                authentication,
                tenantId,
                body.code(),
                body.name()
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(Map.of("id", roleId));
    }

    @PutMapping(
            "/tenants/{tenantId}/roles/{roleId}/permissions"
    )
    public ResponseEntity<Void> setRolePermission(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID roleId,
            @Valid @RequestBody PermissionChange body
    ) {

        service.setRolePermission(
                authentication,
                tenantId,
                roleId,
                body.permission(),
                body.enabled()
        );

        return ResponseEntity.noContent().build();
    }

    @PostMapping(
            "/tenants/{tenantId}/users/{userId}/roles"
    )
    public ResponseEntity<Void> assignRole(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID userId,
            @Valid @RequestBody AssignRole body
    ) {

        service.assignTenantRole(
                authentication,
                tenantId,
                userId,
                body.roleId()
        );

        return ResponseEntity.noContent().build();
    }

    @DeleteMapping(
            "/tenants/{tenantId}/users/{userId}/roles/{roleId}"
    )
    public ResponseEntity<Void> revokeRole(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID userId,
            @PathVariable UUID roleId
    ) {

        service.revokeTenantRole(
                authentication,
                tenantId,
                userId,
                roleId
        );

        return ResponseEntity.noContent().build();
    }

    @PutMapping(
            "/tenants/{tenantId}/users/{userId}/permissions"
    )
    public ResponseEntity<Void> override(
            Authentication authentication,
            @PathVariable UUID tenantId,
            @PathVariable UUID userId,
            @Valid @RequestBody OverrideRequest body
    ) {

        service.setTenantOverride(
                authentication,
                tenantId,
                userId,
                body.permission(),
                body.effect()
        );

        return ResponseEntity.noContent().build();
    }

    @PutMapping("/platform/users/{userId}/role")
    public ResponseEntity<Void> assignPlatform(
            Authentication authentication,
            @PathVariable UUID userId,
            @Valid @RequestBody AssignRole body
    ) {

        service.assignPlatformRole(
                authentication,
                userId,
                body.roleId()
        );

        return ResponseEntity.noContent().build();
    }
}
