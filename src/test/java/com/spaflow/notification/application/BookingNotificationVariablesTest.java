package com.spaflow.notification.application;

import com.spaflow.notification.application.port.out.BookingNotificationContextPort.BookingContext;
import com.spaflow.notification.application.service.BookingNotificationVariables;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BookingNotificationVariablesTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    @Test
    void shouldGenerateAllBookingVariables() {

        var variables = BookingNotificationVariables.from(
                context(
                        Instant.parse("2026-12-10T17:00:00Z"),
                        ZoneId.of("America/Sao_Paulo")
                )
        );

        assertEquals(8, variables.size());

        assertEquals(
                "Spa da Lu",
                variables.get("tenantName")
        );

        assertEquals(
                "Cliente Teste",
                variables.get("customerName")
        );

        assertEquals(
                "Massagem Relaxante",
                variables.get("serviceName")
        );

        assertEquals(
                "Ana Oliveira",
                variables.get("professionalName")
        );

        assertEquals(
                "10/12/2026",
                variables.get("bookingDate")
        );

        assertEquals(
                "14:00",
                variables.get("bookingTime")
        );

        assertEquals(
                "15:00",
                variables.get("bookingEndTime")
        );

        assertEquals(
                BOOKING_ID.toString(),
                variables.get("bookingReference")
        );
    }

    @Test
    void shouldRespectTenantTimezone() {

        var variables = BookingNotificationVariables.from(
                context(
                        Instant.parse("2026-12-10T17:00:00Z"),
                        ZoneId.of("UTC")
                )
        );

        assertEquals(
                "17:00",
                variables.get("bookingTime")
        );

        assertEquals(
                "18:00",
                variables.get("bookingEndTime")
        );
    }

    @Test
    void shouldRespectLocalCalendarDate() {

        var variables = BookingNotificationVariables.from(
                context(
                        Instant.parse("2026-12-10T01:00:00Z"),
                        ZoneId.of("America/Sao_Paulo")
                )
        );

        assertEquals(
                "09/12/2026",
                variables.get("bookingDate")
        );

        assertEquals(
                "22:00",
                variables.get("bookingTime")
        );
    }

    @Test
    void shouldReturnImmutableVariables() {

        var variables = BookingNotificationVariables.from(
                context(
                        Instant.parse("2026-12-10T17:00:00Z"),
                        ZoneId.of("America/Sao_Paulo")
                )
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> variables.put(
                        "customerName",
                        "Alterado"
                )
        );
    }

    @Test
    void shouldRejectNullContext() {

        assertThrows(
                NullPointerException.class,
                () -> BookingNotificationVariables.from(null)
        );
    }

    @Test
    void shouldNotIncludeContactInformation() {

        var variables = BookingNotificationVariables.from(
                context(
                        Instant.parse("2026-12-10T17:00:00Z"),
                        ZoneId.of("America/Sao_Paulo")
                )
        );

        assertFalse(variables.containsKey("customerEmail"));
        assertFalse(variables.containsKey("customerPhone"));

        assertFalse(
                variables.containsValue(
                        "cliente@example.com"
                )
        );
    }

    private BookingContext context(
            Instant start,
            ZoneId zone
    ) {

        return new BookingContext(
                TENANT_ID,
                BOOKING_ID,
                1,
                "CONFIRMED",
                "Spa da Lu",
                "Cliente Teste",
                "cliente@example.com",
                null,
                "Massagem Relaxante",
                "Ana Oliveira",
                zone,
                start,
                start.plusSeconds(3600),
                null
        );
    }
}
