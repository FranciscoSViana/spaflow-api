package com.spaflow.booking.application.usecase;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingAccessTokenCryptoServiceTest {

    private final PublicBookingAccessTokenCryptoService crypto =
            new PublicBookingAccessTokenCryptoService();

    @Test
    void shouldGenerateValidToken() {

        String token = crypto.generateToken();

        assertThat(token)
                .hasSize(43)
                .matches("^[A-Za-z0-9_-]{43}$");

        assertThat(crypto.isValidFormat(token))
                .isTrue();
    }

    @Test
    void shouldGenerateDifferentTokens() {

        Set<String> tokens = new HashSet<>();

        for (int i = 0; i < 1000; i++) {

            assertThat(tokens.add(crypto.generateToken()))
                    .isTrue();
        }
    }

    @Test
    void shouldGenerateDeterministicHash() {

        String token = crypto.generateToken();

        assertThat(crypto.hashToken(token))
                .isEqualTo(crypto.hashToken(token))
                .hasSize(64)
                .matches("^[a-f0-9]{64}$");
    }

    @Test
    void shouldGenerateDifferentHashes() {

        assertThat(crypto.hashToken("A".repeat(43)))
                .isNotEqualTo(
                        crypto.hashToken("B".repeat(43))
                );
    }

    @Test
    void shouldRejectMalformedTokens() {

        assertThat(crypto.isValidFormat(null)).isFalse();
        assertThat(crypto.isValidFormat("")).isFalse();
        assertThat(crypto.isValidFormat("A".repeat(42))).isFalse();
        assertThat(crypto.isValidFormat("A".repeat(44))).isFalse();
        assertThat(crypto.isValidFormat("!".repeat(43))).isFalse();
    }

    @Test
    void shouldRejectHashingInvalidToken() {

        assertThatThrownBy(
                () -> crypto.hashToken("invalid")
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
