package com.spaflow.identity.application.port.in;

public interface RevokeRefreshSessionUseCase {

    void revoke(String rawRefreshToken);
}
