package com.spaflow.access.domain.model;

import java.util.List;
import java.util.UUID;

public final class AccessQueryModels {

    private AccessQueryModels() {
    }

    public enum PermissionScope {
        PLATFORM,
        TENANT
    }

    public record UserSummary(
            UUID id,
            String fullName,
            String email,
            String userStatus,
            boolean emailVerified,
            String membershipStatus,
            String membershipRole,
            String recordNumber
    ) {
        public UserSummary(UUID id, String fullName, String email,
                           String userStatus, boolean emailVerified,
                           String membershipStatus, String membershipRole) {
            this(id, fullName, email, userStatus, emailVerified,
                    membershipStatus, membershipRole, null);
        }
    }

    public record RoleSummary(
            UUID id,
            UUID tenantId,
            String code,
            String displayName,
            boolean systemRole,
            boolean protectedRole
    ) {
    }

    public record PermissionSummary(
            String code,
            String description,
            PermissionScope scope
    ) {
    }

    public record UserPage(
            List<UserSummary> content,
            int page,
            int size,
            long totalElements,
            long totalPages
    ) {

        public UserPage {
            content = List.copyOf(content);
        }

        public static UserPage of(
                List<UserSummary> content,
                int page,
                int size,
                long totalElements
        ) {

            long totalPages = totalElements / size;

            if (totalElements % size != 0) {
                totalPages++;
            }

            return new UserPage(
                    content,
                    page,
                    size,
                    totalElements,
                    totalPages
            );
        }
    }
}
