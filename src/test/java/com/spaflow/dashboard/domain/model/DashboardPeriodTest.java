package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DashboardPeriodTest {

    @Test
    void shouldAcceptSingleDayPeriod() {

        LocalDate date =
                LocalDate.of(2026, 12, 8);

        DashboardPeriod period =
                new DashboardPeriod(date, date);

        assertEquals(1L, period.days());
    }

    @Test
    void shouldRejectInvertedPeriod() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DashboardPeriod(
                        LocalDate.of(2026, 12, 31),
                        LocalDate.of(2026, 12, 1)
                )
        );
    }

    @Test
    void shouldAcceptMaximumPeriod() {

        LocalDate from =
                LocalDate.of(2026, 1, 1);

        DashboardPeriod period =
                new DashboardPeriod(
                        from,
                        from.plusDays(365)
                );

        assertEquals(366L, period.days());
    }

    @Test
    void shouldRejectPeriodAboveMaximum() {

        LocalDate from =
                LocalDate.of(2026, 1, 1);

        assertThrows(
                IllegalArgumentException.class,
                () -> new DashboardPeriod(
                        from,
                        from.plusDays(366)
                )
        );
    }

    @Test
    void shouldConvertPeriodUsingTenantTimezone() {

        DashboardPeriod period =
                new DashboardPeriod(

                        LocalDate.of(2026, 12, 1),

                        LocalDate.of(2026, 12, 31)
                );

        ZoneId zone =
                ZoneId.of("America/Sao_Paulo");

        assertEquals(

                Instant.parse(
                        "2026-12-01T03:00:00Z"
                ),

                period.fromInclusive(zone)
        );

        assertEquals(

                Instant.parse(
                        "2027-01-01T03:00:00Z"
                ),

                period.toExclusive(zone)
        );
    }

    @Test
    void shouldRespectDaylightSavingTransition() {

        LocalDate date =
                LocalDate.of(2026, 3, 8);

        DashboardPeriod period =
                new DashboardPeriod(date, date);

        ZoneId zone =
                ZoneId.of("America/New_York");

        Duration duration = Duration.between(

                period.fromInclusive(zone),

                period.toExclusive(zone)
        );

        assertEquals(
                23L,
                duration.toHours()
        );
    }

    @Test
    void shouldRejectNullStartDate() {

        assertThrows(
                NullPointerException.class,
                () -> new DashboardPeriod(
                        null,
                        LocalDate.of(2026, 12, 31)
                )
        );
    }

    @Test
    void shouldRejectNullEndDate() {

        assertThrows(
                NullPointerException.class,
                () -> new DashboardPeriod(
                        LocalDate.of(2026, 12, 1),
                        null
                )
        );
    }

    @Test
    void shouldRejectMaximumLocalDate() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new DashboardPeriod(
                        LocalDate.MAX,
                        LocalDate.MAX
                )
        );
    }
}
