package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record RefreshSession(
        UUID id,
        UUID familyId,
        UUID userId,
        UUID tenantId,
        String tokenHash,
        Instant createdAt,
        Instant expiresAt,
        Instant revokedAt,
        UUID replacedBySessionId
) {

    public RefreshSession {
        Objects.requireNonNull(id, "ID obrigatório.");
        Objects.requireNonNull(
                familyId,
                "Família da sessão obrigatória."
        );
        Objects.requireNonNull(
                userId,
                "Usuário obrigatório."
        );
        Objects.requireNonNull(
                tokenHash,
                "Hash do token obrigatório."
        );
        Objects.requireNonNull(
                createdAt,
                "Data de criação obrigatória."
        );
        Objects.requireNonNull(
                expiresAt,
                "Data de expiração obrigatória."
        );

        if (!tokenHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    "Hash SHA-256 inválido."
            );
        }

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "Expiração deve ser posterior à criação."
            );
        }
    }

    public boolean isActive(Instant now) {
        Objects.requireNonNull(now);

        return revokedAt == null
                && now.isBefore(expiresAt);
    }

    public RefreshSession revoke(
            Instant now,
            UUID replacementId
    ) {
        Objects.requireNonNull(now);

        return new RefreshSession(
                id,
                familyId,
                userId,
                tenantId,
                tokenHash,
                createdAt,
                expiresAt,
                now,
                replacementId
        );
    }

    @Override
    public String toString() {
        return "RefreshSession[" +
                "id=" + id +
                ", familyId=" + familyId +
                ", userId=" + userId +
                ", tenantId=" + tenantId +
                ", tokenHash=REDACTED" +
                ", createdAt=" + createdAt +
                ", expiresAt=" + expiresAt +
                ", revokedAt=" + revokedAt +
                ", replacedBySessionId=" + replacedBySessionId +
                "]";
    }
}
