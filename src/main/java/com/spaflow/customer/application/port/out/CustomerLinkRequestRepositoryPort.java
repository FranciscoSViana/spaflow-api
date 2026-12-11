package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerLinkRequest;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkRequestRepositoryPort {

    void insert(CustomerLinkRequest request);

    Optional<CustomerLinkRequest> findPending(
            UUID userId,
            UUID tenantId,
            Instant now
    );

    Optional<CustomerLinkRequest> findForUpdate(
            UUID tenantId,
            UUID requestId
    );

    Optional<CustomerLinkRequest> findOwned(
            UUID userId,
            UUID requestId
    );

    void expirePending(
            UUID userId,
            UUID tenantId,
            Instant now
    );

    boolean approve(
            UUID tenantId,
            UUID requestId,
            UUID administratorId,
            UUID authorizationId,
            Instant now
    );

    boolean reject(
            UUID tenantId,
            UUID requestId,
            UUID administratorId,
            Instant now
    );

    boolean cancel(
            UUID userId,
            UUID requestId
    );
}
