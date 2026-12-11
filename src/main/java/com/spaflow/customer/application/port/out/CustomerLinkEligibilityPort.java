package com.spaflow.customer.application.port.out;

import java.util.UUID;

public interface CustomerLinkEligibilityPort {

    boolean lockActiveAccount(UUID userId);

    boolean lockEligibleCustomer(
            UUID tenantId,
            UUID customerId
    );
}
