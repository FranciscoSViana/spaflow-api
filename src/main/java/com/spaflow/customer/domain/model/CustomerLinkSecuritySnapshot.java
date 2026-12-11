package com.spaflow.customer.domain.model;

import java.util.Objects;
import java.util.UUID;

public record CustomerLinkSecuritySnapshot(
        UUID userId,
        UUID tenantId,
        UUID customerId,
        long contactRevision,
        String credentialFingerprint
) {

    public CustomerLinkSecuritySnapshot {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(customerId);
        Objects.requireNonNull(credentialFingerprint);

        if (contactRevision < 0) {

            throw new IllegalArgumentException(
                    "Revisão de contatos inválida."
            );
        }

        if (!credentialFingerprint.matches("[a-f0-9]{64}")) {

            throw new IllegalArgumentException(
                    "Identificação de credencial inválida."
            );
        }
    }

    @Override
    public String toString() {

        return "CustomerLinkSecuritySnapshot["
                + "userId=" + userId
                + ", tenantId=" + tenantId
                + ", customerId=" + customerId
                + ", contactRevision=" + contactRevision
                + ", credentialFingerprint=REDACTED"
                + "]";
    }
}
