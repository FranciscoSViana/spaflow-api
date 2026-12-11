package com.spaflow.customer.application.port.out;

import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkReviewQueryPort {

    Optional<UUID> findRequestOwner(
            UUID tenantId,
            UUID requestId
    );
}
