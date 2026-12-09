package com.spaflow.dashboard.domain.policy;

import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class OccupancyIntervalPolicyTest {

    private static final Instant BASE =
            Instant.parse("2026-12-09T00:00:00Z");

    @Test
    void shouldCalculateCapacityWithoutBookings() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(),

                        List.of(),

                        List.of()
                );

        assertEquals(
                minutes(480),
                metrics.grossCapacityMillis()
        );

        assertEquals(
                minutes(480),
                metrics.freeMillis()
        );
    }

    @Test
    void shouldMergeOverlappingWorkingWindows() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(
                                interval(9, 13),
                                interval(11, 17)
                        ),

                        List.of(),

                        List.of(),

                        List.of()
                );

        assertEquals(
                minutes(480),
                metrics.grossCapacityMillis()
        );
    }

    @Test
    void shouldMergeAdjacentIntervals() {

        var result =
                OccupancyIntervalPolicy.union(

                        List.of(
                                interval(9, 12),
                                interval(12, 17)
                        )
                );

        assertEquals(
                List.of(interval(9, 17)),
                result
        );
    }

    @Test
    void shouldNotDoubleCountOverlappingBlocks() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(
                                interval(10, 12),
                                interval(11, 13)
                        ),

                        List.of(),

                        List.of()
                );

        assertEquals(
                minutes(180),
                metrics.blockedMillis()
        );

        assertEquals(
                minutes(300),
                metrics.netCapacityMillis()
        );
    }

    @Test
    void shouldIgnoreBlocksOutsideWorkingHours() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(
                                interval(7, 9),
                                interval(17, 19)
                        ),

                        List.of(),

                        List.of()
                );

        assertEquals(
                0,
                metrics.blockedMillis()
        );
    }

    @Test
    void shouldClipBlocksToWorkingHours() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(
                                interval(8, 10),
                                interval(16, 18)
                        ),

                        List.of(),

                        List.of()
                );

        assertEquals(
                minutes(120),
                metrics.blockedMillis()
        );
    }

    @Test
    void shouldClipBookingsToNetCapacity() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(interval(12, 13)),

                        List.of(interval(8, 18)),

                        List.of()
                );

        assertEquals(
                minutes(420),
                metrics.occupiedMillis()
        );

        assertEquals(
                0,
                metrics.freeMillis()
        );

        assertEquals(

                new BigDecimal("100.00"),

                metrics.occupancyRate()
        );
    }

    @Test
    void shouldSeparateReservedAndCompletedTime() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(interval(12, 13)),

                        List.of(interval(13, 16)),

                        List.of(interval(9, 11))
                );

        assertEquals(
                minutes(180),
                metrics.reservedMillis()
        );

        assertEquals(
                minutes(120),
                metrics.completedMillis()
        );

        assertEquals(
                minutes(300),
                metrics.occupiedMillis()
        );
    }

    @Test
    void shouldPrioritizeCompletedWhenIntervalsOverlap() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(),

                        List.of(interval(10, 13)),

                        List.of(interval(9, 11))
                );

        assertEquals(
                minutes(120),
                metrics.completedMillis()
        );

        assertEquals(
                minutes(120),
                metrics.reservedMillis()
        );

        assertEquals(
                minutes(240),
                metrics.occupiedMillis()
        );
    }

    @Test
    void shouldNotDoubleCountOverlappingReservations() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(),

                        List.of(
                                interval(10, 12),
                                interval(11, 13)
                        ),

                        List.of()
                );

        assertEquals(
                minutes(180),
                metrics.reservedMillis()
        );
    }

    @Test
    void shouldReturnEmptyWhenEntireCapacityIsBlocked() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(interval(8, 18)),

                        List.of(interval(10, 11)),

                        List.of()
                );

        assertEquals(
                0,
                metrics.netCapacityMillis()
        );

        assertEquals(
                0,
                metrics.occupiedMillis()
        );

        assertNull(
                metrics.occupancyRate()
        );
    }

    @Test
    void shouldReturnEmptyWithoutWorkingWindows() {

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(),

                        List.of(interval(9, 10)),

                        List.of(interval(10, 11)),

                        List.of(interval(11, 12))
                );

        assertEquals(
                0,
                metrics.grossCapacityMillis()
        );

        assertEquals(
                0,
                metrics.occupiedMillis()
        );
    }

    @Test
    void shouldSplitWindowAroundMultipleBlocks() {

        var result =
                OccupancyIntervalPolicy.subtract(

                        List.of(interval(9, 17)),

                        List.of(
                                interval(10, 11),
                                interval(13, 14),
                                interval(15, 16)
                        )
                );

        assertEquals(

                List.of(
                        interval(9, 10),
                        interval(11, 13),
                        interval(14, 15),
                        interval(16, 17)
                ),

                result
        );
    }

    @Test
    void shouldPreserveBufferDuration() {

        Instant start =
                BASE.plus(9, ChronoUnit.HOURS);

        var occupied = new InstantInterval(

                start,

                start.plus(90, ChronoUnit.MINUTES)
        );

        var metrics =
                OccupancyIntervalPolicy.calculate(

                        List.of(interval(9, 17)),

                        List.of(),

                        List.of(occupied),

                        List.of()
                );

        assertEquals(
                minutes(90),
                metrics.occupiedMillis()
        );
    }

    private InstantInterval interval(
            int startHour,
            int endHour
    ) {

        return new InstantInterval(

                BASE.plus(startHour, ChronoUnit.HOURS),

                BASE.plus(endHour, ChronoUnit.HOURS)
        );
    }

    private long minutes(long value) {

        return value * 60_000;
    }
}
