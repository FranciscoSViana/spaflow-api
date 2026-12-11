package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerIdentityOutboxMessage(

        UUID id,
        UUID userId,
        UUID leaseId,
        String encryptedPayload,
        String keyVersion,
        int attempts,
        Instant expiresAt

) {

    public CustomerIdentityOutboxMessage {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(leaseId);
        Objects.requireNonNull(encryptedPayload);
        Objects.requireNonNull(keyVersion);
        Objects.requireNonNull(expiresAt);

        if (attempts < 1 || attempts > 5) {

            throw new IllegalArgumentException(
                    "Quantidade de tentativas inválida."
            );
        }
    }

    @Override
    public String toString() {

        return "CustomerIdentityOutboxMessage["
                + "id=" + id
                + ", attempts=" + attempts
                + ", expiresAt=" + expiresAt
                + ", payload=REDACTED]";
    }
}
