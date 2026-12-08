package com.spaflow.notification.application.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "spaflow.notification.worker")
public record NotificationWorkerProperties(
        boolean enabled,
        Duration fixedDelay,
        Duration leaseDuration,
        int batchSize
) {

    public NotificationWorkerProperties {

        fixedDelay = fixedDelay == null
                ? Duration.ofSeconds(5)
                : fixedDelay;

        leaseDuration = leaseDuration == null
                ? Duration.ofSeconds(60)
                : leaseDuration;

        batchSize = batchSize == 0
                ? 20
                : batchSize;

        if (fixedDelay.compareTo(Duration.ofSeconds(1)) < 0
                || fixedDelay.compareTo(Duration.ofMinutes(5)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid notification worker fixed delay"
            );
        }

        if (leaseDuration.compareTo(Duration.ofSeconds(30)) < 0
                || leaseDuration.compareTo(Duration.ofMinutes(10)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid notification worker lease duration"
            );
        }

        if (batchSize < 1 || batchSize > 100) {

            throw new IllegalArgumentException(
                    "Invalid notification worker batch size"
            );
        }
    }
}
