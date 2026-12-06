package com.spaflow.identity.domain.model;

import java.time.Duration;
import java.util.Objects;

public record SecurityAuditOutboxPolicy(

        int batchSize,

        int maxAttempts,

        Duration initialBackoff,

        Duration maxBackoff

) {

    public SecurityAuditOutboxPolicy {

        Objects.requireNonNull(initialBackoff);
        Objects.requireNonNull(maxBackoff);

        if (batchSize < 1 || batchSize > 100) {

            throw new IllegalArgumentException(
                    "Batch size da outbox inválido."
            );
        }

        if (maxAttempts < 1 || maxAttempts > 100) {

            throw new IllegalArgumentException(
                    "Limite de tentativas inválido."
            );
        }

        if (initialBackoff.compareTo(
                Duration.ofSeconds(1)
        ) < 0) {

            throw new IllegalArgumentException(
                    "Backoff inicial inválido."
            );
        }

        if (maxBackoff.compareTo(initialBackoff) < 0
                || maxBackoff.compareTo(
                Duration.ofHours(24)
        ) > 0) {

            throw new IllegalArgumentException(
                    "Backoff máximo inválido."
            );
        }
    }

    public Duration calculateBackoff(int attempts) {

        if (attempts < 1 || attempts > 100) {

            throw new IllegalArgumentException(
                    "Quantidade de tentativas inválida."
            );
        }

        Duration delay = initialBackoff;

        for (int i = 1; i < attempts; i++) {

            if (delay.compareTo(maxBackoff) >= 0) {

                return maxBackoff;
            }

            delay = delay.multipliedBy(2);
        }

        return delay.compareTo(maxBackoff) > 0
                ? maxBackoff
                : delay;
    }
}
