package com.spaflow.customer.application.usecase;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class OtpNotificationBackoffPolicy {

    private final Duration initialBackoff;
    private final Duration maxBackoff;

    public OtpNotificationBackoffPolicy(
            @Value("${spaflow.public-booking.verification.outbox.initial-backoff:PT5S}")
            Duration initialBackoff,

            @Value("${spaflow.public-booking.verification.outbox.max-backoff:PT60S}")
            Duration maxBackoff
    ) {

        if (initialBackoff == null
                || initialBackoff.compareTo(Duration.ofSeconds(1)) < 0
                || maxBackoff == null
                || maxBackoff.compareTo(initialBackoff) < 0
                || maxBackoff.compareTo(Duration.ofMinutes(10)) > 0) {

            throw new IllegalArgumentException(
                    "Configuração de backoff inválida"
            );
        }

        this.initialBackoff = initialBackoff;
        this.maxBackoff = maxBackoff;
    }

    public Duration calculate(int attempts) {

        if (attempts < 1) {
            throw new IllegalArgumentException(
                    "Número de tentativas inválido"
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
