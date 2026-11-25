package com.spaflow.identity.application.port.in;

public interface RotateRefreshTokenUseCase {

    RotatedRefreshToken rotate(String rawRefreshToken);
}
