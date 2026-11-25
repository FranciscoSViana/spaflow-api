package com.spaflow.shared.domain.ratelimit;

import java.time.Duration;
import java.util.Objects;

public record RateLimitPolicy(
        String name,
        int limit,
        Duration window
) {

    public RateLimitPolicy {

        Objects.requireNonNull(name, "Policy obrigatória");
        Objects.requireNonNull(window, "Janela obrigatória");

        if (!name.matches("[A-Z0-9_]{1,64}")) {
            throw new IllegalArgumentException(
                    "Nome da política inválido."
            );
        }

        if (limit < 1 || limit > 1_000_000) {
            throw new IllegalArgumentException(
                    "Limite de requisições inválido."
            );
        }

        if (window.compareTo(Duration.ofSeconds(1)) < 0
                || window.compareTo(Duration.ofDays(1)) > 0
                || window.getNano() != 0) {

            throw new IllegalArgumentException(
                    "Janela de rate limiting inválida."
            );
        }
    }
}
