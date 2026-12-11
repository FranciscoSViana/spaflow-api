package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.domain.model.AuthenticationContext;

final class PlatformSessionIdentityPolicy {

    private PlatformSessionIdentityPolicy() {
    }

    static ScopedAuthenticatedIdentity requirePlatform(
            ScopedAuthenticatedIdentity identity
    ) {

        if (identity == null
                || identity.context() != AuthenticationContext.PLATFORM
                || identity.tenantId() != null
                || !identity.role().isPlatform()) {

            throw new InvalidCredentialsException();
        }

        return identity;
    }
}
