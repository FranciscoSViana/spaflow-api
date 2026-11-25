package com.spaflow.identity.adapter.out.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Argon2PasswordHasherAdapterTest {

    private Argon2PasswordHasherAdapter passwordHasher;

    @BeforeEach
    void setUp() {
        passwordHasher = new Argon2PasswordHasherAdapter();
    }

    @Test
    void shouldGenerateArgon2idHash() {
        String password = "SpaFlow@SenhaSegura2026!";

        String hash = passwordHasher.hash(password);

        assertNotNull(hash);
        assertTrue(hash.startsWith("$argon2id$"));
        assertNotEquals(password, hash);
    }

    @Test
    void shouldVerifyCorrectPassword() {
        String password = "SpaFlow@SenhaSegura2026!";

        String hash = passwordHasher.hash(password);

        assertTrue(passwordHasher.matches(password, hash));
    }

    @Test
    void shouldRejectIncorrectPassword() {
        String hash = passwordHasher.hash(
                "SpaFlow@SenhaCorreta2026!"
        );

        assertFalse(passwordHasher.matches(
                "SenhaIncorreta",
                hash
        ));
    }

    @Test
    void shouldGenerateDifferentHashesForSamePassword() {
        String password = "SpaFlow@SenhaSegura2026!";

        String firstHash = passwordHasher.hash(password);
        String secondHash = passwordHasher.hash(password);

        assertNotEquals(firstHash, secondHash);

        assertTrue(passwordHasher.matches(
                password,
                firstHash
        ));

        assertTrue(passwordHasher.matches(
                password,
                secondHash
        ));
    }

    @Test
    void shouldRejectBlankPassword() {
        assertThrows(
                IllegalArgumentException.class,
                () -> passwordHasher.hash(" ")
        );
    }

    @Test
    void shouldRejectNullCredentials() {
        assertFalse(passwordHasher.matches(
                null,
                "invalid"
        ));

        assertFalse(passwordHasher.matches(
                "password",
                null
        ));
    }
}
