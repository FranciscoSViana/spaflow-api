package com.spaflow.identity.application.port.in;

public interface PlatformRefreshSessionUseCase {

    IssuedScopedSession rotate(
            String rawRefreshToken,
            SecurityRequestContext context
    );

    void revoke(
            String rawRefreshToken,
            SecurityRequestContext context
    );
}
