package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerAccountTokenTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String HASH =
            "a".repeat(64);

    private static final String FINGERPRINT =
            "b".repeat(64);

    private final UUID userId = UUID.randomUUID();

    @ParameterizedTest
    @EnumSource(CustomerAccountTokenPurpose.class)
    void shouldCreateTokenWithExpectedExpiration(
            CustomerAccountTokenPurpose purpose
    ) {

        CustomerAccountToken token = create(purpose);

        assertEquals(userId, token.userId());

        assertEquals(
                NOW.plus(purpose.ttl()),
                token.expiresAt()
        );

        assertTrue(
                token.canConsume(purpose, NOW)
        );
    }

    @Test
    void shouldRejectDifferentPurpose() {

        CustomerAccountToken token = create(
                CustomerAccountTokenPurpose.EMAIL_VERIFICATION
        );

        assertFalse(
                token.canConsume(
                        CustomerAccountTokenPurpose.PASSWORD_RESET,
                        NOW
                )
        );
    }

    @ParameterizedTest
    @EnumSource(CustomerAccountTokenPurpose.class)
    void shouldRejectExpiredToken(
            CustomerAccountTokenPurpose purpose
    ) {

        CustomerAccountToken token = create(purpose);

        assertFalse(
                token.canConsume(
                        purpose,
                        token.expiresAt()
                )
        );
    }

    @Test
    void shouldRejectTokenBeforeCreation() {

        var purpose =
                CustomerAccountTokenPurpose.PASSWORD_RESET;

        assertFalse(
                create(purpose).canConsume(
                        purpose,
                        NOW.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectConsumedToken() {

        var purpose =
                CustomerAccountTokenPurpose.PASSWORD_RESET;

        CustomerAccountToken token = new CustomerAccountToken(
                UUID.randomUUID(),
                userId,
                purpose,
                HASH,
                FINGERPRINT,
                NOW,
                NOW.plus(purpose.ttl()),
                NOW.plusSeconds(1),
                null
        );

        assertFalse(
                token.canConsume(
                        purpose,
                        NOW.plusSeconds(2)
                )
        );
    }

    @Test
    void shouldRejectRevokedToken() {

        var purpose =
                CustomerAccountTokenPurpose.EMAIL_VERIFICATION;

        CustomerAccountToken token = new CustomerAccountToken(
                UUID.randomUUID(),
                userId,
                purpose,
                HASH,
                FINGERPRINT,
                NOW,
                NOW.plus(purpose.ttl()),
                null,
                NOW.plusSeconds(1)
        );

        assertFalse(
                token.canConsume(
                        purpose,
                        NOW.plusSeconds(2)
                )
        );
    }

    @Test
    void shouldRejectInvalidHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CustomerAccountToken.create(
                        userId,
                        CustomerAccountTokenPurpose.PASSWORD_RESET,
                        "invalid-hash",
                        FINGERPRINT,
                        NOW
                )
        );
    }

    @Test
    void shouldNotExposeSensitiveHashes() {

        String description = create(
                CustomerAccountTokenPurpose.PASSWORD_RESET
        ).toString();

        assertFalse(description.contains(HASH));

        assertFalse(description.contains(FINGERPRINT));
    }

    private CustomerAccountToken create(
            CustomerAccountTokenPurpose purpose
    ) {

        return CustomerAccountToken.create(
                userId,
                purpose,
                HASH,
                FINGERPRINT,
                NOW
        );
    }
}
