package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record RefreshSessionFamily(
        UUID id,
        UUID userId,
        UUID tenantId,
        Instant createdAt,
        Instant revokedAt,
        String revocationReason
) {

    public RefreshSessionFamily {
        Objects.requireNonNull(id, "ID obrigatório");
        Objects.requireNonNull(userId, "Usuário obrigatório");
        Objects.requireNonNull(createdAt, "Criação obrigatória");

        if ((revokedAt == null) != (revocationReason == null)) {
            throw new IllegalArgumentException(
                    "Revogação e motivo devem ser informados juntos"
            );
        }
    }

    public static RefreshSessionFamily create(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {
        return new RefreshSessionFamily(
                UUID.randomUUID(),
                userId,
                tenantId,
                now,
                null,
                null
        );
    }

    public boolean isActive() {
        return revokedAt == null;
    }

    public RefreshSessionFamily revoke(
            Instant now,
            String reason
    ) {
        if (!isActive()) {
            return this;
        }

        Objects.requireNonNull(now);
        Objects.requireNonNull(reason);

        return new RefreshSessionFamily(
                id,
                userId,
                tenantId,
                createdAt,
                now,
                reason
        );
    }
}
