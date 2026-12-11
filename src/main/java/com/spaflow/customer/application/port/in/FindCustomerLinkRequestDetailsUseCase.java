package com.spaflow.customer.application.port.in;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetailsView;

import java.util.UUID;

public interface FindCustomerLinkRequestDetailsUseCase {

    CustomerLinkRequestDetailsView find(
            UUID userId,
            UUID requestId
    );
}
