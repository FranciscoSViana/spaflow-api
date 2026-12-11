package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerAccountTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private final UUID userId = UUID.randomUUID();

    @Test
    void shouldCreateActiveAccount() {

        CustomerAccount account =
                CustomerAccount.create(userId, NOW);

        assertEquals(userId, account.userId());

        assertEquals(
                CustomerAccountStatus.ACTIVE,
                account.status()
        );

        assertEquals(NOW, account.createdAt());
        assertEquals(NOW, account.updatedAt());

        assertTrue(account.canAuthenticate());
    }

    @Test
    void shouldDisableAccount() {

        CustomerAccount account =
                CustomerAccount.create(userId, NOW);

        Instant disabledAt = NOW.plusSeconds(60);

        CustomerAccount disabled =
                account.disable(disabledAt);

        assertEquals(
                CustomerAccountStatus.DISABLED,
                disabled.status()
        );

        assertFalse(disabled.canAuthenticate());

        assertEquals(userId, disabled.userId());
        assertEquals(NOW, disabled.createdAt());
        assertEquals(disabledAt, disabled.updatedAt());
    }

    @Test
    void shouldDisableAccountIdempotently() {

        CustomerAccount disabled =
                CustomerAccount.create(userId, NOW)
                        .disable(NOW.plusSeconds(1));

        assertSame(
                disabled,
                disabled.disable(NOW.plusSeconds(2))
        );
    }

    @Test
    void shouldRejectMissingUser() {

        assertThrows(
                NullPointerException.class,
                () -> CustomerAccount.create(null, NOW)
        );
    }

    @Test
    void shouldRejectInvalidUpdateTime() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CustomerAccount(
                        userId,
                        CustomerAccountStatus.ACTIVE,
                        NOW,
                        NOW.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectInvalidDisableTime() {

        CustomerAccount account =
                CustomerAccount.create(userId, NOW);

        assertThrows(
                IllegalArgumentException.class,
                () -> account.disable(
                        NOW.minusSeconds(1)
                )
        );
    }
}
