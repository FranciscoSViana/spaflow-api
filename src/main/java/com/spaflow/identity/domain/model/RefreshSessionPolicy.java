package com.spaflow.identity.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

public record RefreshSessionPolicy(
        Duration refreshTokenTtl,
        Duration maximumFamilyTtl
) {

    public RefreshSessionPolicy {

        Objects.requireNonNull(
                refreshTokenTtl,
                "TTL do refresh token obrigatório."
        );

        Objects.requireNonNull(
                maximumFamilyTtl,
                "TTL máximo da família obrigatório."
        );

        if (refreshTokenTtl.compareTo(
                Duration.ofMinutes(1)
        ) < 0
                || refreshTokenTtl.compareTo(
                Duration.ofDays(30)
        ) > 0) {

            throw new IllegalArgumentException(
                    "TTL do refresh token deve estar " +
                            "entre 1 minuto e 30 dias."
            );
        }

        if (maximumFamilyTtl.compareTo(
                refreshTokenTtl
        ) < 0
                || maximumFamilyTtl.compareTo(
                Duration.ofDays(90)
        ) > 0) {

            throw new IllegalArgumentException(
                    "TTL máximo da família deve ser " +
                            "maior ou igual ao TTL do refresh " +
                            "e não ultrapassar 90 dias."
            );
        }
    }

    public Instant familyExpiresAt(
            Instant familyCreatedAt
    ) {

        Objects.requireNonNull(familyCreatedAt);

        return familyCreatedAt.plus(maximumFamilyTtl);
    }

    public boolean isFamilyExpired(
            Instant familyCreatedAt,
            Instant now
    ) {

        Objects.requireNonNull(now);

        return !now.isBefore(
                familyExpiresAt(familyCreatedAt)
        );
    }

    public Instant calculateExpiration(
            Instant familyCreatedAt,
            Instant now
    ) {

        Objects.requireNonNull(familyCreatedAt);
        Objects.requireNonNull(now);

        if (now.isBefore(familyCreatedAt)) {

            throw new IllegalArgumentException(
                    "Instante anterior à criação da família."
            );
        }

        Instant absoluteExpiration =
                familyExpiresAt(familyCreatedAt);

        if (!now.isBefore(absoluteExpiration)) {

            throw new IllegalStateException(
                    "Família de autenticação expirada."
            );
        }

        Instant slidingExpiration =
                now.plus(refreshTokenTtl);

        return slidingExpiration.isBefore(
                absoluteExpiration
        )
                ? slidingExpiration
                : absoluteExpiration;
    }
}
