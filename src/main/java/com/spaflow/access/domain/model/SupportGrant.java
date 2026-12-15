package com.spaflow.access.domain.model;

import java.time.Instant;
import java.util.*;

public record SupportGrant(

        UUID id,

        UUID userId,

        UUID tenantId,

        UUID grantedBy,

        String reason,

        Instant expiresAt,

        Instant revokedAt,

        Instant createdAt,

        List<String> permissionCodes

) {

    private static final int MAX_REASON_LENGTH = 500;

    private static final int MAX_PERMISSION_CODE_LENGTH = 150;

    private static final String TENANT_PERMISSION_PREFIX =
            "tenant.";

    public SupportGrant {

        Objects.requireNonNull(id, "id");

        Objects.requireNonNull(userId, "userId");

        Objects.requireNonNull(tenantId, "tenantId");

        Objects.requireNonNull(grantedBy, "grantedBy");

        Objects.requireNonNull(reason, "reason");

        Objects.requireNonNull(expiresAt, "expiresAt");

        Objects.requireNonNull(createdAt, "createdAt");

        Objects.requireNonNull(
                permissionCodes,
                "permissionCodes"
        );

        validateReason(reason);

        validateExpiration(
                createdAt,
                expiresAt
        );

        validateRevocation(
                createdAt,
                revokedAt
        );

        permissionCodes = normalizePermissionCodes(
                permissionCodes
        );
    }

    public SupportGrantStatus statusAt(
            Instant referenceTime
    ) {

        Objects.requireNonNull(
                referenceTime,
                "referenceTime"
        );

        if (revokedAt != null) {

            return SupportGrantStatus.REVOKED;
        }

        if (!referenceTime.isBefore(expiresAt)) {

            return SupportGrantStatus.EXPIRED;
        }

        return SupportGrantStatus.ACTIVE;
    }

    public boolean isActiveAt(
            Instant referenceTime
    ) {

        return statusAt(referenceTime)
                == SupportGrantStatus.ACTIVE;
    }

    public boolean containsPermission(
            String permissionCode
    ) {

        return permissionCode != null
                && permissionCodes.contains(
                permissionCode
        );
    }

    private static void validateReason(
            String reason
    ) {

        if (reason.isBlank()
                || reason.length() > MAX_REASON_LENGTH) {

            throw new IllegalArgumentException(
                    "Invalid support grant reason"
            );
        }
    }

    private static void validateExpiration(
            Instant createdAt,
            Instant expiresAt
    ) {

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Expiration must be after creation"
            );
        }
    }

    private static void validateRevocation(
            Instant createdAt,
            Instant revokedAt
    ) {

        if (revokedAt != null
                && revokedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Revocation cannot precede creation"
            );
        }
    }

    private static List<String> normalizePermissionCodes(
            List<String> permissionCodes
    ) {

        Set<String> uniqueCodes = new HashSet<>();

        List<String> normalizedCodes =
                new ArrayList<>(permissionCodes.size());

        for (String permissionCode : permissionCodes) {

            validatePermissionCode(permissionCode);

            if (!uniqueCodes.add(permissionCode)) {

                throw new IllegalArgumentException(
                        "Duplicate support grant permission"
                );
            }

            normalizedCodes.add(permissionCode);
        }

        normalizedCodes.sort(String::compareTo);

        return List.copyOf(normalizedCodes);
    }

    private static void validatePermissionCode(
            String permissionCode
    ) {

        if (permissionCode == null
                || permissionCode.isBlank()
                || !permissionCode.equals(
                permissionCode.strip()
        )
                || permissionCode.length()
                > MAX_PERMISSION_CODE_LENGTH
                || !permissionCode.startsWith(
                TENANT_PERMISSION_PREFIX
        )
                || permissionCode.length()
                == TENANT_PERMISSION_PREFIX.length()) {

            throw new IllegalArgumentException(
                    "Invalid support grant permission code"
            );
        }
    }
}
