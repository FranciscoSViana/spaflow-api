package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkConfirmationPort {

    Optional<CustomerAccountLinkAuthorization> lockAuthorization(
            UUID userId,
            UUID requestId
    );

    boolean confirm(
            UUID userId,
            UUID requestId,
            UUID authorizationId,
            Instant now
    );
}
