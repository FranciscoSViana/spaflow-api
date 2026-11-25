package com.spaflow.identity.adapter.out.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SecureRefreshTokenGeneratorTest {

    private SecureRefreshTokenGenerator generator;

    @BeforeEach
    void setUp() {
        generator = new SecureRefreshTokenGenerator();
    }

    @Test
    void shouldGenerateUrlSafeToken() {
        String token = generator.generate();

        assertNotNull(token);
        assertEquals(43, token.length());
        assertTrue(token.matches("[A-Za-z0-9_-]{43}"));
    }

    @Test
    void shouldGenerateUniqueTokens() {
        Set<String> tokens = new HashSet<>();

        for (int i = 0; i < 100; i++) {
            assertTrue(tokens.add(generator.generate()));
        }

        assertEquals(100, tokens.size());
    }

    @Test
    void shouldGenerateSha256Hash() {
        String token = generator.generate();

        String hash = generator.hash(token);

        assertEquals(64, hash.length());
        assertTrue(hash.matches("[0-9a-f]{64}"));
        assertNotEquals(token, hash);
    }

    @Test
    void shouldGenerateSameHashForSameToken() {
        String token = generator.generate();

        assertEquals(
                generator.hash(token),
                generator.hash(token)
        );
    }

    @Test
    void shouldGenerateDifferentHashesForDifferentTokens() {
        String firstToken = generator.generate();
        String secondToken = generator.generate();

        assertNotEquals(
                generator.hash(firstToken),
                generator.hash(secondToken)
        );
    }

    @Test
    void shouldRejectInvalidToken() {
        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hash(null)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> generator.hash(" ")
        );
    }
}
