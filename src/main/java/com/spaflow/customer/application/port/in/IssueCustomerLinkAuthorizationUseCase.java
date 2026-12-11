package com.spaflow.customer.application.port.in;

import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;

import java.util.UUID;

public interface IssueCustomerLinkAuthorizationUseCase {

    IssuedCustomerLinkAuthorization issue(
            UUID administratorUserId,
            UUID tenantId,
            UUID customerId,
            UUID customerUserId
    );
}
