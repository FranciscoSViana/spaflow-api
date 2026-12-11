package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.CustomerIdentityOutboxMessage;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerIdentityOutboxRepositoryPort {

    Optional<CustomerIdentityOutboxMessage> claim(
            Instant now,
            Instant leaseUntil
    );

    boolean isDeliverable(
            UUID id,
            UUID leaseId,
            Instant now
    );

    boolean markSent(
            UUID id,
            UUID leaseId,
            Instant now
    );

    boolean markFailure(
            UUID id,
            UUID leaseId,
            Instant now,
            Instant nextAttemptAt
    );

    boolean cancel(
            UUID id,
            UUID leaseId
    );

    int cancelUnavailable(Instant now);
}
