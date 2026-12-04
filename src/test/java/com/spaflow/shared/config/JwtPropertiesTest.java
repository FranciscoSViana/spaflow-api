package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class JwtPropertiesTest {

    @Test
    void shouldRedactKeysFromStringRepresentation() {

        String privateKey = "sensitive-private-key-test";
        String publicKey = "public-key-test";

        JwtProperties properties = new JwtProperties(
                "https://auth.spaflow.test",
                "spaflow-api-test",
                Duration.ofMinutes(10),
                "test-key-1",
                privateKey,
                publicKey
        );

        String representation = properties.toString();

        assertFalse(representation.contains(privateKey));
        assertFalse(representation.contains(publicKey));

        assertTrue(
                representation.contains(
                        "privateKeyBase64=REDACTED"
                )
        );

        assertTrue(
                representation.contains(
                        "publicKeyBase64=REDACTED"
                )
        );

        assertTrue(
                representation.contains("test-key-1")
        );

        assertEquals(
                privateKey,
                properties.privateKeyBase64()
        );

        assertEquals(
                publicKey,
                properties.publicKeyBase64()
        );
    }
}
