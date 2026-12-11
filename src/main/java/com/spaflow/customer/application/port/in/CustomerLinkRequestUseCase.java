package com.spaflow.customer.application.port.in;

import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;

import java.util.UUID;

public interface CustomerLinkRequestUseCase {

    CustomerLinkRequestView request(
            UUID userId,
            String spaSlug
    );

    CustomerLinkRequestView find(
            UUID userId,
            UUID requestId
    );

    IssuedCustomerLinkAuthorization approve(
            UUID administratorId,
            UUID tenantId,
            UUID requestId,
            UUID customerId
    );

    void reject(
            UUID administratorId,
            UUID tenantId,
            UUID requestId
    );

    void cancel(
            UUID userId,
            UUID requestId
    );
}
