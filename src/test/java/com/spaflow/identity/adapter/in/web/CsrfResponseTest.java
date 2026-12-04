package com.spaflow.identity.adapter.in.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CsrfResponseTest {

    @Test
    void shouldRedactTokenFromStringRepresentation() {

        String token = "csrf-test-sensitive-value";

        CsrfController.CsrfResponse response =
                new CsrfController.CsrfResponse(
                        "X-XSRF-TOKEN",
                        token
                );

        String representation = response.toString();

        assertFalse(
                representation.contains(token)
        );

        assertTrue(
                representation.contains("token=REDACTED")
        );

        assertTrue(
                representation.contains("X-XSRF-TOKEN")
        );

        assertEquals(
                token,
                response.token()
        );
    }
}
