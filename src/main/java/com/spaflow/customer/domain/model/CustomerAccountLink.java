package com.spaflow.customer.domain.model;

import com.spaflow.customer.domain.exception.CustomerDomainException;

import java.time.Instant;
import java.util.UUID;

public record CustomerAccountLink(
        UUID id,
        UUID userId,
        UUID tenantId,
        UUID customerId,
        Instant linkedAt
) {

    public CustomerAccountLink {
        if (id == null
                || userId == null
                || tenantId == null
                || customerId == null
                || linkedAt == null) {

            throw new CustomerDomainException(
                    "Identificação do vínculo da conta inválida."
            );
        }
    }

    public static CustomerAccountLink create(
            UUID userId,
            UUID tenantId,
            UUID customerId,
            Instant linkedAt
    ) {
        return new CustomerAccountLink(
                UUID.randomUUID(),
                userId,
                tenantId,
                customerId,
                linkedAt
        );
    }

    public boolean belongsTo(
            UUID requestedUserId,
            UUID requestedTenantId
    ) {
        return userId.equals(requestedUserId)
                && tenantId.equals(requestedTenantId);
    }
}
