package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record TenantLoginSelection(
        UUID id,
        UUID userId,
        String tokenHash,
        String credentialFingerprint,
        Set<UUID> tenantIds,
        Instant createdAt,
        Instant expiresAt,
        Instant consumedAt
) {

    public TenantLoginSelection {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tokenHash);
        Objects.requireNonNull(credentialFingerprint);
        Objects.requireNonNull(tenantIds);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);

        tenantIds = Set.copyOf(tenantIds);

        if (tokenHash.isBlank()
                || tokenHash.length() > 128
                || credentialFingerprint.isBlank()
                || credentialFingerprint.length() > 128) {

            throw new IllegalArgumentException(
                    "Identificação da seleção inválida."
            );
        }

        if (tenantIds.size() < 2) {

            throw new IllegalArgumentException(
                    "A seleção exige múltiplos estabelecimentos."
            );
        }

        if (!expiresAt.isAfter(createdAt)) {

            throw new IllegalArgumentException(
                    "Expiração da seleção inválida."
            );
        }

        if (consumedAt != null
                && (consumedAt.isBefore(createdAt)
                || !consumedAt.isBefore(expiresAt))) {

            throw new IllegalArgumentException(
                    "Data de consumo inválida."
            );
        }
    }

    public boolean canSelect(
            UUID tenantId,
            Instant now
    ) {

        return tenantId != null
                && now != null
                && consumedAt == null
                && !now.isBefore(createdAt)
                && now.isBefore(expiresAt)
                && tenantIds.contains(tenantId);
    }

    @Override
    public String toString() {

        return "TenantLoginSelection["
                + "id=" + id
                + ", userId=" + userId
                + ", tenantIds=" + tenantIds
                + ", createdAt=" + createdAt
                + ", expiresAt=" + expiresAt
                + ", consumedAt=" + consumedAt
                + "]";
    }
}
