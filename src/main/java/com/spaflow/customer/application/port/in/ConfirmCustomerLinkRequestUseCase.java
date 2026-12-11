package com.spaflow.customer.application.port.in;

import com.spaflow.customer.domain.model.CustomerAccountLink;

import java.util.UUID;

public interface ConfirmCustomerLinkRequestUseCase {

    CustomerAccountLink confirm(
            UUID userId,
            UUID requestId
    );
}
