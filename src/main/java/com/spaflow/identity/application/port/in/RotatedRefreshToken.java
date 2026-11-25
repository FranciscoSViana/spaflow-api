package com.spaflow.identity.application.port.in;

public record RotatedRefreshToken(
        String refreshToken,
        AuthenticatedIdentity identity
) {
}
