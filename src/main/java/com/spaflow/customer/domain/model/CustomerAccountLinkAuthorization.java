package com.spaflow.customer.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerAccountLinkAuthorization(
        UUID id,
        UUID userId,
        UUID tenantId,
        UUID customerId,
        String tokenHash,
        CustomerAccountLinkProof proofType,
        Instant createdAt,
        Instant expiresAt,
        Instant consumedAt,
        Instant revokedAt
) {

    public CustomerAccountLinkAuthorization {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(customerId);
        Objects.requireNonNull(tokenHash);
        Objects.requireNonNull(proofType);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(expiresAt);

        if (!tokenHash.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException(
                    "Hash de autorização inválido."
            );
        }

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "Expiração inválida."
            );
        }

        if (proofType != CustomerAccountLinkProof.VERIFIED_CONTACTS
                && proofType != CustomerAccountLinkProof.AUTHORIZED_REVIEW) {

            throw new IllegalArgumentException(
                    "Comprovação de titularidade inválida."
            );
        }

        if (consumedAt != null
                && (consumedAt.isBefore(createdAt)
                || !consumedAt.isBefore(expiresAt))) {

            throw new IllegalArgumentException(
                    "Consumo da autorização inválido."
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
                    "Estado terminal inválido."
            );
        }
    }

    public boolean canConsume(
            UUID requestedUserId,
            Instant now
    ) {

        Objects.requireNonNull(now);

        return userId.equals(requestedUserId)
                && consumedAt == null
                && revokedAt == null
                && !now.isBefore(createdAt)
                && now.isBefore(expiresAt);
    }

    @Override
    public String toString() {

        return "CustomerAccountLinkAuthorization["
                + "id=" + id
                + ", userId=" + userId
                + ", tenantId=" + tenantId
                + ", customerId=" + customerId
                + ", tokenHash=REDACTED"
                + ", proofType=" + proofType
                + ", expiresAt=" + expiresAt
                + "]";
    }
}
