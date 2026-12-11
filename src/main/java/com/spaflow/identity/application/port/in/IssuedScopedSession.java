package com.spaflow.identity.application.port.in;

import java.time.Instant;
import java.util.Objects;

public record IssuedScopedSession(
        String accessToken,
        String refreshToken,
        ScopedAuthenticatedIdentity identity,
        Instant refreshExpiresAt
) {

    public IssuedScopedSession {
        Objects.requireNonNull(accessToken);
        Objects.requireNonNull(refreshToken);
        Objects.requireNonNull(identity);
        Objects.requireNonNull(refreshExpiresAt);

        if (accessToken.isBlank() || refreshToken.isBlank()) {
            throw new IllegalArgumentException(
                    "Tokens obrigatórios."
            );
        }
    }

    @Override
    public String toString() {
        return "IssuedScopedSession[" +
                "identity=" + identity +
                ", refreshExpiresAt=" + refreshExpiresAt +
                ", tokens=REDACTED]";
    }
}
