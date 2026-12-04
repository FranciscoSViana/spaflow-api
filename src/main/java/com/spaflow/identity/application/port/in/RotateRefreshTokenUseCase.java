package com.spaflow.identity.application.port.in;

public interface RotateRefreshTokenUseCase {

    RotatedRefreshToken rotate(
            String rawRefreshToken,
            SecurityRequestContext context
    );

    default RotatedRefreshToken rotate(
            String rawRefreshToken
    ) {
        return rotate(
                rawRefreshToken,
                SecurityRequestContext.empty()
        );
    }
}
