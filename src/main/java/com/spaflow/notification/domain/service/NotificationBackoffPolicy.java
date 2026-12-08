package com.spaflow.notification.domain.service;

import com.spaflow.notification.domain.exception
        .NotificationDomainException;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

public final class NotificationBackoffPolicy {

    private final List<Duration> delays;

    public NotificationBackoffPolicy(
            List<Duration> delays
    ) {

        Objects.requireNonNull(delays);

        if (delays.isEmpty() || delays.size() > 19) {

            throw new NotificationDomainException(
                    "Invalid notification backoff configuration"
            );
        }

        Duration previous = Duration.ZERO;

        for (Duration delay : delays) {

            if (delay == null
                    || delay.compareTo(Duration.ofSeconds(1)) < 0
                    || delay.compareTo(Duration.ofHours(24)) > 0
                    || delay.compareTo(previous) < 0) {

                throw new NotificationDomainException(
                        "Invalid notification backoff delay"
                );
            }

            previous = delay;
        }

        this.delays = List.copyOf(delays);
    }

    public static NotificationBackoffPolicy defaults() {

        return new NotificationBackoffPolicy(
                List.of(
                        Duration.ofSeconds(30),
                        Duration.ofMinutes(2),
                        Duration.ofMinutes(10),
                        Duration.ofMinutes(30)
                )
        );
    }

    public Duration calculate(int attempts) {

        if (attempts < 1 || attempts > 20) {

            throw new NotificationDomainException(
                    "Invalid notification attempt number"
            );
        }

        int index = Math.min(
                attempts - 1,
                delays.size() - 1
        );

        return delays.get(index);
    }

    public Duration calculate(
            int attempts,
            Duration providerRetryAfter
    ) {

        Duration configured = calculate(attempts);

        if (providerRetryAfter == null) {

            return configured;
        }

        if (providerRetryAfter.isNegative()) {

            throw new NotificationDomainException(
                    "Invalid provider retry delay"
            );
        }

        return providerRetryAfter.compareTo(configured) > 0
                ? providerRetryAfter
                : configured;
    }
}
