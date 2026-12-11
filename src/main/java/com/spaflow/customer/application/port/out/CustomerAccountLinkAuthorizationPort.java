package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerAccountLinkAuthorizationPort {

    void save(
            CustomerAccountLinkAuthorization authorization
    );

    Optional<CustomerAccountLinkAuthorization> findForUpdate(
            UUID userId,
            String tokenHash
    );

    void revokeOutstanding(
            UUID userId,
            UUID tenantId,
            Instant now
    );

    boolean consume(
            UUID authorizationId,
            UUID userId,
            Instant now
    );
}
