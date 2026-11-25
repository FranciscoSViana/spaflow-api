package com.spaflow.booking.domain.model;

import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingAccessVerificationTest {

    private static final Instant NOW = Instant.parse("2026-11-25T15:00:00Z");

    private static final String HASH = "a".repeat(64);

    private static final Duration COOLDOWN = Duration.ofSeconds(60);

    private PublicBookingAccessVerification verification(
            int attempts,
            int resends,
            Instant expiresAt,
            Instant consumedAt
    ) {

        return new PublicBookingAccessVerification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                VerificationChannel.EMAIL,
                HASH,
                attempts,
                resends,
                NOW,
                expiresAt,
                NOW,
                consumedAt,
                consumedAt
        );
    }

    private PublicBookingAccessVerification active() {

        return verification(
                0,
                0,
                NOW.plusSeconds(300),
                null
        );
    }

    @Test
    void shouldAllowVerificationWhileActive() {

        assertThat(active().canVerifyAt(
                NOW.plusSeconds(1)
        )).isTrue();
    }

    @Test
    void shouldAllowVerificationAtCreation() {

        assertThat(active().canVerifyAt(NOW))
                .isTrue();
    }

    @Test
    void shouldRejectVerificationBeforeCreation() {

        assertThat(active().canVerifyAt(
                NOW.minusSeconds(1)
        )).isFalse();
    }

    @Test
    void shouldRejectVerificationAtExactExpiration() {

        assertThat(active().canVerifyAt(
                NOW.plusSeconds(300)
        )).isFalse();
    }

    @Test
    void shouldRejectExpiredVerification() {

        assertThat(active().canVerifyAt(
                NOW.plusSeconds(301)
        )).isFalse();
    }

    @Test
    void shouldAllowVerificationWithFourFailedAttempts() {

        assertThat(verification(
                4, 0,
                NOW.plusSeconds(300),
                null
        ).canVerifyAt(NOW)).isTrue();
    }

    @Test
    void shouldRejectVerificationWithFiveFailedAttempts() {

        assertThat(verification(
                5, 0,
                NOW.plusSeconds(300),
                null
        ).canVerifyAt(NOW)).isFalse();
    }

    @Test
    void shouldRejectConsumedVerification() {

        assertThat(verification(
                0, 0,
                NOW.plusSeconds(300),
                NOW.plusSeconds(10)
        ).canVerifyAt(
                NOW.plusSeconds(20)
        )).isFalse();
    }

    @Test
    void shouldRejectResendBeforeCooldown() {

        assertThat(active().canResendAt(
                NOW.plusSeconds(59),
                COOLDOWN
        )).isFalse();
    }

    @Test
    void shouldAllowResendAtExactCooldown() {

        assertThat(active().canResendAt(
                NOW.plusSeconds(60),
                COOLDOWN
        )).isTrue();
    }

    @Test
    void shouldAllowResendAfterExpiration() {

        assertThat(active().canResendAt(
                NOW.plusSeconds(301),
                COOLDOWN
        )).isTrue();
    }

    @Test
    void shouldAllowResendAfterMaximumAttempts() {

        assertThat(verification(
                5, 0,
                NOW.plusSeconds(300),
                null
        ).canResendAt(
                NOW.plusSeconds(60),
                COOLDOWN
        )).isTrue();
    }

    @Test
    void shouldRejectResendAfterMaximumResends() {

        assertThat(verification(
                0, 3,
                NOW.plusSeconds(300),
                null
        ).canResendAt(
                NOW.plusSeconds(60),
                COOLDOWN
        )).isFalse();
    }

    @Test
    void shouldRejectResendAfterConsumption() {

        assertThat(verification(
                0, 0,
                NOW.plusSeconds(300),
                NOW.plusSeconds(10)
        ).canResendAt(
                NOW.plusSeconds(60),
                COOLDOWN
        )).isFalse();
    }

    @Test
    void shouldRejectInvalidAttempts() {

        assertThatThrownBy(() -> verification(
                6, 0,
                NOW.plusSeconds(300),
                null
        )).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldRejectInvalidResendCount() {

        assertThatThrownBy(() -> verification(
                0, 4,
                NOW.plusSeconds(300),
                null
        )).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldRejectInvalidExpiration() {

        assertThatThrownBy(() -> verification(
                0, 0,
                NOW,
                null
        )).isInstanceOf(
                IllegalArgumentException.class
        );
    }

    @Test
    void shouldNotExposeCodeHash() {

        assertThat(active().toString())
                .doesNotContain(HASH)
                .contains("[REDACTED]");
    }
}
