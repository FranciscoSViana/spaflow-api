package com.spaflow.customer.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerAccountLinkAudit(
        UUID id,
        UUID userId,
        UUID tenantId,
        UUID customerId,
        EventType eventType,
        CustomerAccountLinkProof proofType,
        Instant occurredAt
) {

    public enum EventType {

        LINK_CREATED,

        LINK_REVOKED
    }

    public CustomerAccountLinkAudit {

        Objects.requireNonNull(id);
        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(customerId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(proofType);
        Objects.requireNonNull(occurredAt);
    }

    public static CustomerAccountLinkAudit created(
            UUID userId,
            UUID tenantId,
            UUID customerId,
            CustomerAccountLinkProof proofType,
            Instant now
    ) {

        return new CustomerAccountLinkAudit(
                UUID.randomUUID(),
                userId,
                tenantId,
                customerId,
                EventType.LINK_CREATED,
                proofType,
                now
        );
    }
}
