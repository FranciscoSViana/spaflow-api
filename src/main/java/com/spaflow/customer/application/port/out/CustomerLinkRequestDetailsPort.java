package com.spaflow.customer.application.port.out;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetails;

import java.util.Optional;
import java.util.UUID;

public interface CustomerLinkRequestDetailsPort {

    Optional<CustomerLinkRequestDetails> findOwned(
            UUID userId,
            UUID requestId
    );
}
