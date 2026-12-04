package com.spaflow.identity.application.port.in;

public interface RevokeRefreshSessionUseCase {

    void revoke(
            String rawRefreshToken,
            SecurityRequestContext context
    );

    default void revoke(String rawRefreshToken) {

        revoke(
                rawRefreshToken,
                SecurityRequestContext.empty()
        );
    }
}
