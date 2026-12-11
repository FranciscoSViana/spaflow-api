package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerLinkSecuritySnapshot;

import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkSecurityPort {

    Optional<CustomerLinkSecuritySnapshot> capture(
            UUID userId,
            UUID tenantId,
            UUID customerId
    );

    boolean matchesCurrentState(
            UUID authorizationId,
            UUID userId
    );
}
