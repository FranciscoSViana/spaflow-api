package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class BookingStatusSummaryTest {

    @Test
    void shouldCalculateTotalBookings() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        10,
                        20,
                        50,
                        10,
                        5,
                        5
                );

        assertEquals(
                100L,
                summary.total()
        );
    }

    @Test
    void shouldCalculateCompletionRate() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        10,
                        20,
                        50,
                        10,
                        5,
                        5
                );

        assertEquals(
                new BigDecimal("50.00"),
                summary.completionRate()
        );
    }

    @Test
    void shouldCalculateCancellationRate() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        10,
                        20,
                        50,
                        10,
                        5,
                        5
                );

        assertEquals(
                new BigDecimal("10.00"),
                summary.cancellationRate()
        );
    }

    @Test
    void shouldCalculateNoShowRate() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        10,
                        20,
                        50,
                        10,
                        5,
                        5
                );

        assertEquals(
                new BigDecimal("5.00"),
                summary.noShowRate()
        );
    }

    @Test
    void shouldCalculateExpirationRate() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        10,
                        20,
                        50,
                        10,
                        5,
                        5
                );

        assertEquals(
                new BigDecimal("5.00"),
                summary.expirationRate()
        );
    }

    @Test
    void shouldReturnZeroRatesForEmptySummary() {

        BookingStatusSummary summary =
                BookingStatusSummary.empty();

        BigDecimal zero =
                new BigDecimal("0.00");

        assertAll(

                () -> assertEquals(
                        0L,
                        summary.total()
                ),

                () -> assertEquals(
                        zero,
                        summary.completionRate()
                ),

                () -> assertEquals(
                        zero,
                        summary.cancellationRate()
                ),

                () -> assertEquals(
                        zero,
                        summary.noShowRate()
                ),

                () -> assertEquals(
                        zero,
                        summary.expirationRate()
                )
        );
    }

    @Test
    void shouldRoundRatesToTwoDecimalPlaces() {

        BookingStatusSummary summary =
                new BookingStatusSummary(
                        0,
                        0,
                        2,
                        1,
                        0,
                        0
                );

        assertEquals(

                new BigDecimal("66.67"),

                summary.completionRate()
        );

        assertEquals(

                new BigDecimal("33.33"),

                summary.cancellationRate()
        );
    }

    @Test
    void shouldRejectNegativeCounters() {

        assertAll(

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                -1, 0, 0, 0, 0, 0
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                0, -1, 0, 0, 0, 0
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                0, 0, -1, 0, 0, 0
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                0, 0, 0, -1, 0, 0
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                0, 0, 0, 0, -1, 0
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> new BookingStatusSummary(
                                0, 0, 0, 0, 0, -1
                        )
                )
        );
    }
}
