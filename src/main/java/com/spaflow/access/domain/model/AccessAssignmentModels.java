package com.spaflow.access.domain.model;

import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;

import java.util.List;
import java.util.UUID;

public final class AccessAssignmentModels {

    private AccessAssignmentModels() {
    }

    public enum PermissionEffect {
        ALLOW,
        DENY
    }

    public record PermissionOverride(
            String permissionCode,
            String description,
            PermissionEffect effect
    ) {
    }

    public record RolePermissions(
            UUID tenantId,
            UUID roleId,
            List<PermissionSummary> permissions
    ) {
        public RolePermissions {
            permissions = List.copyOf(permissions);
        }
    }

    public record UserRoles(
            UUID tenantId,
            UUID userId,
            List<RoleSummary> roles
    ) {
        public UserRoles {
            roles = List.copyOf(roles);
        }
    }

    public record UserPermissions(
            UUID tenantId,
            UUID userId,
            List<PermissionSummary> assignedPermissions,
            List<PermissionOverride> overrides
    ) {
        public UserPermissions {
            assignedPermissions = List.copyOf(
                    assignedPermissions
            );

            overrides = List.copyOf(overrides);
        }
    }
}
