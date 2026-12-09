package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class BookingTrendTest {

    private static final LocalDate FROM =
            LocalDate.of(2026, 12, 1);

    private static final LocalDate TO =
            LocalDate.of(2026, 12, 3);

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW =
            Instant.parse("2026-12-08T18:00:00Z");

    @Test
    void shouldAcceptCompleteDailySeries() {

        BookingTrend trend = createTrend(

                List.of(

                        point(FROM, FROM),

                        point(
                                FROM.plusDays(1),
                                FROM.plusDays(1)
                        ),

                        point(TO, TO)
                )
        );

        assertEquals(
                3,
                trend.points().size()
        );
    }

    @Test
    void shouldRejectEmptySeries() {

        assertThrows(

                IllegalArgumentException.class,

                () -> createTrend(List.of())
        );
    }

    @Test
    void shouldRejectMissingDay() {

        assertThrows(

                IllegalArgumentException.class,

                () -> createTrend(

                        List.of(

                                point(FROM, FROM),

                                point(TO, TO)
                        )
                )
        );
    }

    @Test
    void shouldRejectIncompleteSeries() {

        assertThrows(

                IllegalArgumentException.class,

                () -> createTrend(

                        List.of(
                                point(FROM, FROM)
                        )
                )
        );
    }

    @Test
    void shouldRejectDuplicateDay() {

        assertThrows(

                IllegalArgumentException.class,

                () -> createTrend(

                        List.of(

                                point(FROM, FROM),

                                point(FROM, FROM)
                        )
                )
        );
    }

    @Test
    void shouldRejectInvertedPoint() {

        assertThrows(

                IllegalArgumentException.class,

                () -> point(TO, FROM)
        );
    }

    @Test
    void shouldRejectInvalidDailyBucket() {

        assertThrows(

                IllegalArgumentException.class,

                () -> createTrend(

                        List.of(
                                point(FROM, TO)
                        )
                )
        );
    }

    @Test
    void shouldKeepImmutablePoints() {

        List<BookingTrendPoint> points =
                new ArrayList<>(

                        List.of(

                                point(FROM, FROM),

                                point(
                                        FROM.plusDays(1),
                                        FROM.plusDays(1)
                                ),

                                point(TO, TO)
                        )
                );

        BookingTrend trend =
                createTrend(points);

        points.clear();

        assertEquals(
                3,
                trend.points().size()
        );

        assertThrows(

                UnsupportedOperationException.class,

                () -> trend.points().clear()
        );
    }

    private BookingTrend createTrend(
            List<BookingTrendPoint> points
    ) {

        return new BookingTrend(

                new OperationalDashboardFilter(

                        new DashboardPeriod(FROM, TO),

                        null,

                        null
                ),

                DashboardGranularity.DAY,

                ZONE,

                NOW,

                points
        );
    }

    private BookingTrendPoint point(

            LocalDate from,

            LocalDate to

    ) {

        return new BookingTrendPoint(

                from,

                to,

                BookingStatusSummary.empty()
        );
    }
}
