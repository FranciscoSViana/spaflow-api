package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerLinkSecuritySnapshot;

import java.util.UUID;

public interface CustomerLinkAuthorizationIssuerPort {

    void insert(
            CustomerAccountLinkAuthorization authorization,
            CustomerLinkSecuritySnapshot snapshot,
            UUID authorizedByUserId
    );
}
