package com.spaflow.shared.application.exception;

import java.time.Duration;

public class RateLimitExceededException
        extends RuntimeException {

    private final Duration retryAfter;

    public RateLimitExceededException(Duration retryAfter) {

        super("Limite de requisições atingido.");

        if (retryAfter == null
                || retryAfter.isNegative()
                || retryAfter.isZero()) {

            throw new IllegalArgumentException(
                    "Retry-After inválido."
            );
        }

        this.retryAfter = retryAfter;
    }

    public Duration getRetryAfter() {
        return retryAfter;
    }
}
