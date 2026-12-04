package com.spaflow.customer.application.usecase;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class PublicCustomerVerificationResultTest {

    @Test
    void shouldNotExposeVerificationTokenInToString() {

        String token = "A".repeat(43);

        Instant expiresAt = Instant.parse("2026-12-03T12:30:00Z");

        var result =
                new PublicCustomerVerificationService.VerifyResult(
                        true,
                        token,
                        expiresAt
                );

        String description = result.toString();

        assertAll(
                () -> assertFalse(
                        description.contains(token)
                ),
                () -> assertTrue(
                        description.contains(
                                "verificationToken=[REDACTED]"
                        )
                ),
                () -> assertTrue(result.verified()),
                () -> assertEquals(
                        token,
                        result.verificationToken()
                ),
                () -> assertEquals(
                        expiresAt,
                        result.tokenExpiresAt()
                )
        );
    }

    @Test
    void shouldReturnInvalidResultWithoutToken() {

        var result =
                PublicCustomerVerificationService
                        .VerifyResult.invalid();

        assertAll(
                () -> assertFalse(result.verified()),
                () -> assertNull(
                        result.verificationToken()
                ),
                () -> assertNull(
                        result.tokenExpiresAt()
                ),
                () -> assertTrue(
                        result.toString().contains(
                                "verificationToken=[REDACTED]"
                        )
                )
        );
    }
}
