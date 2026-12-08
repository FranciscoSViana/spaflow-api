package com.spaflow.notification.application;

import com.spaflow.notification.application.config.NotificationWorkerProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class NotificationWorkerPropertiesTest {

    @Test
    void shouldApplyDefaultConfiguration() {

        NotificationWorkerProperties properties =
                new NotificationWorkerProperties(
                        false,
                        null,
                        null,
                        0
                );

        assertFalse(properties.enabled());

        assertEquals(
                Duration.ofSeconds(5),
                properties.fixedDelay()
        );

        assertEquals(
                Duration.ofSeconds(60),
                properties.leaseDuration()
        );

        assertEquals(
                20,
                properties.batchSize()
        );
    }

    @Test
    void shouldRejectTooShortFixedDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NotificationWorkerProperties(
                        true,
                        Duration.ofMillis(100),
                        Duration.ofSeconds(60),
                        20
                )
        );
    }

    @Test
    void shouldRejectTooLongFixedDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NotificationWorkerProperties(
                        true,
                        Duration.ofMinutes(6),
                        Duration.ofSeconds(60),
                        20
                )
        );
    }

    @Test
    void shouldRejectTooShortLease() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NotificationWorkerProperties(
                        true,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10),
                        20
                )
        );
    }

    @Test
    void shouldRejectTooLongLease() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NotificationWorkerProperties(
                        true,
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(11),
                        20
                )
        );
    }

    @Test
    void shouldRejectInvalidBatchSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new NotificationWorkerProperties(
                        true,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(60),
                        101
                )
        );
    }
}
