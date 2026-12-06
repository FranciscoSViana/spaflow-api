package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class SecurityAuditOutboxPolicyTest {

    private final SecurityAuditOutboxPolicy policy =
            new SecurityAuditOutboxPolicy(
                    20,
                    10,
                    Duration.ofSeconds(5),
                    Duration.ofMinutes(15)
            );

    @ParameterizedTest
    @CsvSource({
            "1, 5",
            "2, 10",
            "3, 20",
            "4, 40",
            "5, 80",
            "6, 160",
            "7, 320",
            "8, 640",
            "9, 900",
            "10, 900",
            "100, 900"
    })
    void shouldCalculateExponentialBackoff(
            int attempts,
            long expectedSeconds
    ) {

        assertEquals(
                Duration.ofSeconds(expectedSeconds),
                policy.calculateBackoff(attempts)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void shouldRejectInvalidAttempts(int attempts) {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateBackoff(attempts)
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void shouldRejectInvalidBatchSize(int batchSize) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SecurityAuditOutboxPolicy(
                        batchSize,
                        10,
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(15)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 101})
    void shouldRejectInvalidMaxAttempts(int maxAttempts) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SecurityAuditOutboxPolicy(
                        20,
                        maxAttempts,
                        Duration.ofSeconds(5),
                        Duration.ofMinutes(15)
                )
        );
    }

    @Test
    void shouldRejectInvalidInitialBackoff() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SecurityAuditOutboxPolicy(
                        20,
                        10,
                        Duration.ofMillis(500),
                        Duration.ofMinutes(15)
                )
        );
    }

    @Test
    void shouldRejectMaximumBelowInitialBackoff() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SecurityAuditOutboxPolicy(
                        20,
                        10,
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(5)
                )
        );
    }

    @Test
    void shouldRejectMaximumAboveTwentyFourHours() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new SecurityAuditOutboxPolicy(
                        20,
                        10,
                        Duration.ofSeconds(5),
                        Duration.ofHours(25)
                )
        );
    }

    @Test
    void shouldAcceptEqualInitialAndMaximumBackoff() {

        SecurityAuditOutboxPolicy fixed =
                new SecurityAuditOutboxPolicy(
                        20,
                        10,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5)
                );

        assertEquals(
                Duration.ofSeconds(5),
                fixed.calculateBackoff(10)
        );
    }
}
