package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerAccountToken(
        UUID id,
        UUID userId,
        CustomerAccountTokenPurpose purpose,
        String tokenHash,
        String credentialFingerprint,
        Instant createdAt,
        Instant expiresAt,
        Instant consumedAt,
        Instant revokedAt
) {

    public CustomerAccountToken {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(purpose);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);

        validateHash(tokenHash);
        validateHash(credentialFingerprint);

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "Expiração inválida."
            );
        }

        if (consumedAt != null
                && (consumedAt.isBefore(createdAt)
                || !consumedAt.isBefore(expiresAt))) {

            throw new IllegalArgumentException(
                    "Consumo inválido."
            );
        }

        if (revokedAt != null
                && revokedAt.isBefore(createdAt)) {

            throw new IllegalArgumentException(
                    "Revogação inválida."
            );
        }

        if (consumedAt != null && revokedAt != null) {

            throw new IllegalArgumentException(
                    "Token consumido não pode ser revogado."
            );
        }
    }

    public static CustomerAccountToken create(
            UUID userId,
            CustomerAccountTokenPurpose purpose,
            String tokenHash,
            String credentialFingerprint,
            Instant now
    ) {

        return new CustomerAccountToken(
                UUID.randomUUID(),
                userId,
                purpose,
                tokenHash,
                credentialFingerprint,
                now,
                now.plus(purpose.ttl()),
                null,
                null
        );
    }

    public boolean canConsume(
            CustomerAccountTokenPurpose expectedPurpose,
            Instant now
    ) {

        return expectedPurpose == purpose
                && now != null
                && consumedAt == null
                && revokedAt == null
                && !now.isBefore(createdAt)
                && now.isBefore(expiresAt);
    }

    private static void validateHash(String hash) {

        if (hash == null
                || !hash.matches("[a-fA-F0-9]{64}")) {

            throw new IllegalArgumentException(
                    "Hash inválido."
            );
        }
    }

    @Override
    public String toString() {

        return "CustomerAccountToken["
                + "id=" + id
                + ", userId=" + userId
                + ", purpose=" + purpose
                + ", createdAt=" + createdAt
                + ", expiresAt=" + expiresAt
                + ", consumedAt=" + consumedAt
                + ", revokedAt=" + revokedAt
                + "]";
    }
}
