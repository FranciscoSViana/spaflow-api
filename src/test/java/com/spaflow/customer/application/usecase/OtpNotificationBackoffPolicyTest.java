package com.spaflow.customer.application.usecase;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OtpNotificationBackoffPolicyTest {

    private final OtpNotificationBackoffPolicy policy =
            new OtpNotificationBackoffPolicy(
                    Duration.ofSeconds(5),
                    Duration.ofSeconds(60)
            );

    @Test
    void shouldCalculateFirstRetry() {
        assertEquals(
                Duration.ofSeconds(5),
                policy.calculate(1)
        );
    }

    @Test
    void shouldCalculateExponentialBackoff() {
        assertEquals(
                Duration.ofSeconds(10),
                policy.calculate(2)
        );

        assertEquals(
                Duration.ofSeconds(20),
                policy.calculate(3)
        );

        assertEquals(
                Duration.ofSeconds(40),
                policy.calculate(4)
        );
    }

    @Test
    void shouldRespectMaximumBackoff() {
        assertEquals(
                Duration.ofSeconds(60),
                policy.calculate(5)
        );

        assertEquals(
                Duration.ofSeconds(60),
                policy.calculate(100)
        );
    }

    @Test
    void shouldRejectInvalidAttempts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculate(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculate(-1)
        );
    }

    @Test
    void shouldRejectInvalidConfiguration() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new OtpNotificationBackoffPolicy(
                        Duration.ZERO,
                        Duration.ofSeconds(60)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new OtpNotificationBackoffPolicy(
                        Duration.ofSeconds(60),
                        Duration.ofSeconds(5)
                )
        );
    }
}
