package com.spaflow.identity.application.port.in;

public interface CustomerRefreshSessionUseCase {

    IssuedScopedSession rotate(
            String rawRefreshToken,
            SecurityRequestContext context
    );

    void revoke(
            String rawRefreshToken,
            SecurityRequestContext context
    );
}
