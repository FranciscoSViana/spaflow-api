package com.spaflow.identity.application.port.in;

public record IssuedLoginSession(
        String accessToken,
        String refreshToken,
        AuthenticatedIdentity identity
) {

    public IssuedLoginSession {

        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalArgumentException(
                    "Access token é obrigatório"
            );
        }

        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalArgumentException(
                    "Refresh token é obrigatório"
            );
        }

        if (identity == null) {
            throw new IllegalArgumentException(
                    "Identidade autenticada é obrigatória"
            );
        }
    }
}
