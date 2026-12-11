package com.spaflow.customer.application.port.out;

import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkTenantPort {

    Optional<UUID> findEligibleTenantBySlug(
            String slug
    );
}
