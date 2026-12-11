package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;

final class CustomerSessionIdentityPolicy {

    private CustomerSessionIdentityPolicy() {
    }

    static ScopedAuthenticatedIdentity requireCustomer(
            ScopedAuthenticatedIdentity identity
    ) {

        if (identity == null
                || identity.userId() == null
                || identity.tenantId() != null
                || identity.context() != AuthenticationContext.CUSTOMER
                || identity.role() != AuthenticationRole.CUSTOMER) {

            throw new InvalidCredentialsException();
        }

        return identity;
    }
}
