package com.spaflow.access.domain.model;

import java.time.Instant;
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
        Instant createdAt
) {

    public SupportGrant {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(grantedBy);
        Objects.requireNonNull(reason);
        Objects.requireNonNull(expiresAt);
        Objects.requireNonNull(createdAt);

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
}
