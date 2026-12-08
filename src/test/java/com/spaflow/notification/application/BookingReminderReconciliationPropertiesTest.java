package com.spaflow.notification.application;

import com.spaflow.notification.application.config.BookingReminderReconciliationProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class BookingReminderReconciliationPropertiesTest {

    @Test
    void shouldApplyDefaultConfiguration() {

        var properties =
                new BookingReminderReconciliationProperties(
                        false,
                        null,
                        0,
                        0
                );

        assertFalse(properties.enabled());

        assertEquals(
                Duration.ofSeconds(60),
                properties.fixedDelay()
        );

        assertEquals(50, properties.batchSize());

        assertEquals(
                20,
                properties.configurationBatchSize()
        );
    }

    @Test
    void shouldAcceptCustomConfiguration() {

        var properties =
                new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofMinutes(5),
                        80,
                        30
                );

        assertTrue(properties.enabled());

        assertEquals(
                Duration.ofMinutes(5),
                properties.fixedDelay()
        );

        assertEquals(80, properties.batchSize());

        assertEquals(
                30,
                properties.configurationBatchSize()
        );
    }

    @Test
    void shouldRejectTooShortFixedDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofSeconds(9),
                        50,
                        20
                )
        );
    }

    @Test
    void shouldRejectTooLongFixedDelay() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofMinutes(31),
                        50,
                        20
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void shouldRejectInvalidCandidateBatchSize(
            int batchSize
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofMinutes(1),
                        batchSize,
                        20
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101})
    void shouldRejectInvalidConfigurationBatchSize(
            int batchSize
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofMinutes(1),
                        50,
                        batchSize
                )
        );
    }

    @Test
    void shouldAcceptMinimumValues() {

        assertDoesNotThrow(
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofSeconds(10),
                        1,
                        1
                )
        );
    }

    @Test
    void shouldAcceptMaximumValues() {

        assertDoesNotThrow(
                () -> new BookingReminderReconciliationProperties(
                        true,
                        Duration.ofMinutes(30),
                        100,
                        100
                )
        );
    }
}
