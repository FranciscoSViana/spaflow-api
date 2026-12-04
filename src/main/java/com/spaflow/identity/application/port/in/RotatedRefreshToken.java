package com.spaflow.identity.application.port.in;

import java.time.Instant;
import java.util.Objects;

public record RotatedRefreshToken(
        String accessToken,
        String refreshToken,
        AuthenticatedIdentity identity,
        Instant refreshExpiresAt
) {

    public RotatedRefreshToken {

        if (accessToken == null || accessToken.isBlank()) {

            throw new IllegalArgumentException(
                    "Access token obrigatório."
            );
        }

        if (refreshToken == null || refreshToken.isBlank()) {

            throw new IllegalArgumentException(
                    "Refresh token obrigatório."
            );
        }

        Objects.requireNonNull(
                identity,
                "Identidade obrigatória."
        );

        Objects.requireNonNull(
                refreshExpiresAt,
                "Expiração do refresh token obrigatória."
        );
    }

    @Override
    public String toString() {

        return "RotatedRefreshToken[" +
                "accessToken=REDACTED" +
                ", refreshToken=REDACTED" +
                ", userId=" + identity.userId() +
                ", tenantId=" + identity.tenantId() +
                ", role=" + identity.role() +
                ", refreshExpiresAt=" + refreshExpiresAt +
                "]";
    }
}
