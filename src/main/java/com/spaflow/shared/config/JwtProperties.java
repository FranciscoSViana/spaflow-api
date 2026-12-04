package com.spaflow.shared.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "spaflow.security.jwt")
public record JwtProperties(
        String issuer,
        String audience,
        Duration accessTokenTtl,
        String keyId,
        String privateKeyBase64,
        String publicKeyBase64
) {

    public JwtProperties {

        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException(
                    "JWT issuer obrigatório."
            );
        }

        if (audience == null || audience.isBlank()) {
            throw new IllegalArgumentException(
                    "JWT audience obrigatório."
            );
        }

        if (accessTokenTtl == null
                || accessTokenTtl.compareTo(
                Duration.ofMinutes(1)
        ) < 0
                || accessTokenTtl.compareTo(
                Duration.ofMinutes(15)
        ) > 0) {

            throw new IllegalArgumentException(
                    "JWT TTL deve estar entre 1 e 15 minutos."
            );
        }

        if (keyId == null || keyId.isBlank()) {
            throw new IllegalArgumentException(
                    "JWT keyId obrigatório."
            );
        }

        if (privateKeyBase64 == null
                || privateKeyBase64.isBlank()
                || publicKeyBase64 == null
                || publicKeyBase64.isBlank()) {

            throw new IllegalArgumentException(
                    "Chaves RSA obrigatórias."
            );
        }
    }

    @Override
    public String toString() {

        return "JwtProperties[" +
                "issuer=" + issuer +
                ", audience=" + audience +
                ", accessTokenTtl=" + accessTokenTtl +
                ", keyId=" + keyId +
                ", privateKeyBase64=REDACTED" +
                ", publicKeyBase64=REDACTED]";
    }
}
