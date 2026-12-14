package com.spaflow.access.domain.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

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

    public SupportGrant {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(grantedBy);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(expiresAt);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(permissionCodes);

        if (reason.isBlank()
                || reason.length() > 500) {

            throw new IllegalArgumentException(
                    "Justificativa inválida"
            );
        }

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Expiração inválida"
            );
        }

        if (revokedAt != null
                && revokedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Revogação inválida"
            );
        }

        for (String permissionCode : permissionCodes) {

            if (permissionCode == null
                    || permissionCode.isBlank()
                    || permissionCode.length() > 150
                    || !permissionCode.startsWith("tenant.")
                    || !permissionCode.equals(
                    permissionCode.trim()
            )) {

                throw new IllegalArgumentException(
                        "Permissão de suporte inválida"
                );
            }
        }

        if (permissionCodes.stream()
                .distinct()
                .count() != permissionCodes.size()) {

            throw new IllegalArgumentException(
                    "Permissões de suporte duplicadas"
            );
        }

        permissionCodes = permissionCodes.stream()
                .sorted()
                .toList();
    }

    public SupportGrantStatus statusAt(Instant now) {

        Objects.requireNonNull(now);

        if (revokedAt != null) {

            return SupportGrantStatus.REVOKED;
        }

        if (!expiresAt.isAfter(now)) {

            return SupportGrantStatus.EXPIRED;
        }

        return SupportGrantStatus.ACTIVE;
    }

    public boolean isActiveAt(Instant now) {

        return statusAt(now)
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
}
