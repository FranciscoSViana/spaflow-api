package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TenantLoginSelectionTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private final UUID tenantA = UUID.randomUUID();

    private final UUID tenantB = UUID.randomUUID();

    @Test
    void shouldAllowFirstEligibleTenant() {

        assertTrue(
                selection(null).canSelect(
                        tenantA,
                        NOW.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldAllowSecondEligibleTenant() {

        assertTrue(
                selection(null).canSelect(
                        tenantB,
                        NOW.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectUnknownTenant() {

        assertFalse(
                selection(null).canSelect(
                        UUID.randomUUID(),
                        NOW
                )
        );
    }

    @Test
    void shouldRejectMissingTenant() {

        assertFalse(
                selection(null).canSelect(
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectConsumedSelection() {

        assertFalse(
                selection(NOW.plusSeconds(1))
                        .canSelect(
                                tenantA,
                                NOW.plusSeconds(2)
                        )
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 300, 301, 600})
    void shouldRejectInvalidSelectionTime(
            long seconds
    ) {

        assertFalse(
                selection(null).canSelect(
                        tenantA,
                        NOW.plusSeconds(seconds)
                )
        );
    }

    @Test
    void shouldAllowSelectionBeforeExpiration() {

        assertTrue(
                selection(null).canSelect(
                        tenantA,
                        NOW.plusSeconds(299)
                )
        );
    }

    @Test
    void shouldRejectSingleTenantSelection() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        Set.of(tenantA),
                        NOW.plusSeconds(300),
                        null
                )
        );
    }

    @Test
    void shouldRejectInvalidExpiration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        Set.of(tenantA, tenantB),
                        NOW,
                        null
                )
        );
    }

    @Test
    void shouldRejectConsumptionAfterExpiration() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        Set.of(tenantA, tenantB),
                        NOW.plusSeconds(300),
                        NOW.plusSeconds(301)
                )
        );
    }

    @Test
    void shouldProtectTenantOptionsFromMutation() {

        Set<UUID> options =
                new HashSet<>(
                        Set.of(tenantA, tenantB)
                );

        var selection = create(
                options,
                NOW.plusSeconds(300),
                null
        );

        options.clear();

        assertEquals(
                2,
                selection.tenantIds().size()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> selection.tenantIds().clear()
        );
    }

    @Test
    void shouldNotExposeSensitiveValuesInToString() {

        String result =
                selection(null).toString();

        assertFalse(
                result.contains("secret-token-hash")
        );

        assertFalse(
                result.contains("secret-credential-fingerprint")
        );
    }

    private TenantLoginSelection selection(
            Instant consumedAt
    ) {

        return create(
                Set.of(tenantA, tenantB),
                NOW.plusSeconds(300),
                consumedAt
        );
    }

    private TenantLoginSelection create(
            Set<UUID> options,
            Instant expiresAt,
            Instant consumedAt
    ) {

        return new TenantLoginSelection(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "secret-token-hash",
                "secret-credential-fingerprint",
                options,
                NOW,
                expiresAt,
                consumedAt
        );
    }
}
