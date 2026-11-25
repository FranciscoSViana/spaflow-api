package com.spaflow.booking.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingAccessTokenTest {

    private static final Instant CREATED =
            Instant.parse("2026-11-25T15:00:00Z");

    private static final Instant EXPIRES =
            CREATED.plusSeconds(1800);

    private PublicBookingAccessToken token(
            Instant expiresAt,
            Instant revokedAt
    ) {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "a".repeat(64),
                CREATED,
                expiresAt,
                revokedAt
        );
    }

    @Test
    void shouldBeActiveDuringValidity() {

        assertThat(
                token(EXPIRES, null)
                        .isActiveAt(CREATED.plusSeconds(60))
        ).isTrue();
    }

    @Test
    void shouldBeActiveAtCreation() {

        assertThat(
                token(EXPIRES, null).isActiveAt(CREATED)
        ).isTrue();
    }

    @Test
    void shouldRejectExpiredToken() {

        assertThat(
                token(EXPIRES, null)
                        .isActiveAt(EXPIRES.plusSeconds(1))
        ).isFalse();
    }

    @Test
    void shouldRejectTokenAtExactExpiration() {

        assertThat(
                token(EXPIRES, null).isActiveAt(EXPIRES)
        ).isFalse();
    }

    @Test
    void shouldRejectRevokedToken() {

        assertThat(
                token(EXPIRES, CREATED.plusSeconds(10))
                        .isActiveAt(CREATED.plusSeconds(20))
        ).isFalse();
    }

    @Test
    void shouldRejectTokenBeforeCreation() {

        assertThat(
                token(EXPIRES, null)
                        .isActiveAt(CREATED.minusSeconds(1))
        ).isFalse();
    }

    @Test
    void shouldRejectInvalidExpiration() {

        assertThatThrownBy(
                () -> token(CREATED, null)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInvalidRevocation() {

        assertThatThrownBy(
                () -> token(EXPIRES, CREATED.minusSeconds(1))
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRedactHashFromToString() {

        assertThat(token(EXPIRES, null).toString())
                .contains("[REDACTED]")
                .doesNotContain("a".repeat(64));
    }
}
