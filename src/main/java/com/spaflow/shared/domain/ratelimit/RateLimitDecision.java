package com.spaflow.shared.domain.ratelimit;

import java.time.Duration;
import java.util.Objects;

public record RateLimitDecision(
        boolean allowed,
        int remaining,
        Duration retryAfter
) {

    public RateLimitDecision {

        Objects.requireNonNull(retryAfter);

        if (remaining < 0 || retryAfter.isNegative()) {
            throw new IllegalArgumentException(
                    "Decisão de rate limiting inválida."
            );
        }

        if (allowed && !retryAfter.isZero()) {
            throw new IllegalArgumentException(
                    "Requisição permitida não deve possuir Retry-After."
            );
        }

        if (!allowed
                && (remaining != 0 || retryAfter.isZero())) {

            throw new IllegalArgumentException(
                    "Decisão de bloqueio inválida."
            );
        }
    }

    public static RateLimitDecision allowed(int remaining) {

        return new RateLimitDecision(
                true,
                remaining,
                Duration.ZERO
        );
    }

    public static RateLimitDecision denied(Duration retryAfter) {

        return new RateLimitDecision(
                false,
                0,
                retryAfter
        );
    }
}
