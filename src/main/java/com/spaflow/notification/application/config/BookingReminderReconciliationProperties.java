package com.spaflow.notification.application.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(
        prefix = "spaflow.notification.reconciliation"
)
public record BookingReminderReconciliationProperties(

        boolean enabled,

        Duration fixedDelay,

        int batchSize,

        int configurationBatchSize

) {

    public BookingReminderReconciliationProperties {

        fixedDelay = fixedDelay == null
                ? Duration.ofSeconds(60)
                : fixedDelay;

        batchSize = batchSize == 0
                ? 50
                : batchSize;

        configurationBatchSize = configurationBatchSize == 0
                ? 20
                : configurationBatchSize;

        if (fixedDelay.compareTo(Duration.ofSeconds(10)) < 0
                || fixedDelay.compareTo(Duration.ofMinutes(30)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid reminder reconciliation fixed delay"
            );
        }

        if (batchSize < 1 || batchSize > 100) {

            throw new IllegalArgumentException(
                    "Invalid reminder reconciliation batch size"
            );
        }

        if (configurationBatchSize < 1
                || configurationBatchSize > 100) {

            throw new IllegalArgumentException(
                    "Invalid reminder reconciliation configuration batch size"
            );
        }
    }
}
