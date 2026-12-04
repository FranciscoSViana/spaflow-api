package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class RefreshSessionPolicyTest {

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T12:00:00Z");

    private final RefreshSessionPolicy policy =
            new RefreshSessionPolicy(
                    Duration.ofDays(7),
                    Duration.ofDays(30)
            );

    @Test
    void shouldCalculateInitialExpiration() {

        assertEquals(
                CREATED_AT.plus(Duration.ofDays(7)),
                policy.calculateExpiration(
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }

    @Test
    void shouldCalculateSlidingExpiration() {

        Instant now =
                CREATED_AT.plus(Duration.ofDays(5));

        assertEquals(
                CREATED_AT.plus(Duration.ofDays(12)),
                policy.calculateExpiration(
                        CREATED_AT,
                        now
                )
        );
    }

    @Test
    void shouldLimitExpirationToFamilyDeadline() {

        Instant now =
                CREATED_AT.plus(Duration.ofDays(28));

        assertEquals(
                CREATED_AT.plus(Duration.ofDays(30)),
                policy.calculateExpiration(
                        CREATED_AT,
                        now
                )
        );
    }

    @Test
    void shouldCalculateAbsoluteExpiration() {

        assertEquals(
                CREATED_AT.plus(Duration.ofDays(30)),
                policy.familyExpiresAt(CREATED_AT)
        );
    }

    @Test
    void shouldAllowFamilyBeforeDeadline() {

        Instant now = policy.familyExpiresAt(
                CREATED_AT
        ).minusNanos(1);

        assertFalse(
                policy.isFamilyExpired(
                        CREATED_AT,
                        now
                )
        );
    }

    @Test
    void shouldExpireFamilyAtExactDeadline() {

        assertTrue(
                policy.isFamilyExpired(
                        CREATED_AT,
                        policy.familyExpiresAt(CREATED_AT)
                )
        );
    }

    @Test
    void shouldExpireFamilyAfterDeadline() {

        assertTrue(
                policy.isFamilyExpired(
                        CREATED_AT,
                        CREATED_AT.plus(Duration.ofDays(31))
                )
        );
    }

    @Test
    void shouldRejectRotationAtDeadline() {

        assertThrows(
                IllegalStateException.class,
                () -> policy.calculateExpiration(
                        CREATED_AT,
                        policy.familyExpiresAt(CREATED_AT)
                )
        );
    }

    @Test
    void shouldRejectRotationAfterDeadline() {

        assertThrows(
                IllegalStateException.class,
                () -> policy.calculateExpiration(
                        CREATED_AT,
                        CREATED_AT.plus(Duration.ofDays(31))
                )
        );
    }

    @Test
    void shouldRejectInstantBeforeFamilyCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateExpiration(
                        CREATED_AT,
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectZeroRefreshTtl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ZERO,
                        Duration.ofDays(30)
                )
        );
    }

    @Test
    void shouldRejectNegativeRefreshTtl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ofDays(-1),
                        Duration.ofDays(30)
                )
        );
    }

    @Test
    void shouldRejectExcessiveRefreshTtl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ofDays(31),
                        Duration.ofDays(60)
                )
        );
    }

    @Test
    void shouldRejectFamilyTtlBelowRefreshTtl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        Duration.ofDays(5)
                )
        );
    }

    @Test
    void shouldRejectExcessiveFamilyTtl() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        Duration.ofDays(91)
                )
        );
    }

    @Test
    void shouldRejectNullRefreshTtl() {

        assertThrows(
                NullPointerException.class,
                () -> new RefreshSessionPolicy(
                        null,
                        Duration.ofDays(30)
                )
        );
    }

    @Test
    void shouldRejectNullFamilyTtl() {

        assertThrows(
                NullPointerException.class,
                () -> new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        null
                )
        );
    }

    @Test
    void shouldAcceptEqualRefreshAndFamilyTtl() {

        RefreshSessionPolicy equalPolicy =
                new RefreshSessionPolicy(
                        Duration.ofDays(7),
                        Duration.ofDays(7)
                );

        assertEquals(
                CREATED_AT.plus(Duration.ofDays(7)),
                equalPolicy.calculateExpiration(
                        CREATED_AT,
                        CREATED_AT
                )
        );
    }
}
