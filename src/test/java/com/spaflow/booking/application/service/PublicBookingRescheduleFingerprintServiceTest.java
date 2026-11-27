package com.spaflow.booking.application.service;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PublicBookingRescheduleFingerprintServiceTest {

    private final PublicBookingRescheduleFingerprintService service = new PublicBookingRescheduleFingerprintService();

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final UUID BOOKING_ID = UUID.randomUUID();

    private static final Instant EXPECTED_START = Instant.parse("2026-12-10T14:00:00Z");

    private static final Instant REQUESTED_START = Instant.parse("2026-12-10T16:00:00Z");

    @Test
    void shouldGenerateSha256HexFingerprint() {

        String hash = generate("Alteração de horário");

        assertNotNull(hash);

        assertEquals(64, hash.length());

        assertTrue(
                hash.matches("^[0-9a-f]{64}$")
        );
    }

    @Test
    void shouldGenerateSameFingerprintForSameRequest() {

        assertEquals(
                generate("Alteração de horário"),
                generate("Alteração de horário")
        );
    }

    @Test
    void shouldSupportNullReason() {

        assertEquals(
                generate(null),
                generate(null)
        );
    }

    @Test
    void shouldDifferentiateNullAndEmptyReason() {

        assertNotEquals(
                generate(null),
                generate("")
        );
    }

    @Test
    void shouldDifferentiateReason() {

        assertNotEquals(
                generate("Motivo A"),
                generate("Motivo B")
        );
    }

    @Test
    void shouldDifferentiateTenant() {

        String original = generate(null);

        String different = service.generate(
                UUID.randomUUID(),
                BOOKING_ID,
                EXPECTED_START,
                0L,
                REQUESTED_START,
                null
        );

        assertNotEquals(original, different);
    }

    @Test
    void shouldDifferentiateBooking() {

        String original = generate(null);

        String different = service.generate(
                TENANT_ID,
                UUID.randomUUID(),
                EXPECTED_START,
                0L,
                REQUESTED_START,
                null
        );

        assertNotEquals(original, different);
    }

    @Test
    void shouldDifferentiateExpectedStart() {

        String original = generate(null);

        String different = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START.plusSeconds(900),
                0L,
                REQUESTED_START,
                null
        );

        assertNotEquals(original, different);
    }

    @Test
    void shouldDifferentiateRequestedStart() {

        String original = generate(null);

        String different = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                0L,
                REQUESTED_START.plusSeconds(900),
                null
        );

        assertNotEquals(original, different);
    }

    @Test
    void shouldRejectNullTenant() {

        assertThrows(
                NullPointerException.class,
                () -> service.generate(
                        null,
                        BOOKING_ID,
                        EXPECTED_START,
                        0L,
                        REQUESTED_START,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullBooking() {

        assertThrows(
                NullPointerException.class,
                () -> service.generate(
                        TENANT_ID,
                        null,
                        EXPECTED_START,
                        0L,
                        REQUESTED_START,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullExpectedStart() {

        assertThrows(
                NullPointerException.class,
                () -> service.generate(
                        TENANT_ID,
                        BOOKING_ID,
                        null,
                        0L,
                        REQUESTED_START,
                        null
                )
        );
    }

    @Test
    void shouldRejectNullRequestedStart() {

        assertThrows(
                NullPointerException.class,
                () -> service.generate(
                        TENANT_ID,
                        BOOKING_ID,
                        EXPECTED_START,
                        0L,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldGenerateDifferentHashWhenRevisionChanges() {

        String original = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                0L,
                REQUESTED_START,
                null
        );

        String different = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                1L,
                REQUESTED_START,
                null
        );

        assertNotEquals(original, different);
    }

    @Test
    void shouldRejectNegativeExpectedRevision() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.generate(
                        TENANT_ID,
                        BOOKING_ID,
                        EXPECTED_START,
                        -1L,
                        REQUESTED_START,
                        null
                )
        );
    }

    @Test
    void shouldGenerateDeterministicHashForMaximumRevision() {

        String first = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                Long.MAX_VALUE,
                REQUESTED_START,
                null
        );

        String second = service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                Long.MAX_VALUE,
                REQUESTED_START,
                null
        );

        assertEquals(first, second);
    }

    private String generate(String reason) {

        return service.generate(
                TENANT_ID,
                BOOKING_ID,
                EXPECTED_START,
                0L,
                REQUESTED_START,
                reason
        );
    }
}
