package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class OccupancyMetricsTest {

    @Test
    void shouldCalculateNetCapacity() {

        var metrics =
                new OccupancyMetrics(480, 60, 300, 15);

        assertEquals(
                420,
                metrics.netCapacityMillis()
        );
    }

    @Test
    void shouldCalculateOccupiedTime() {

        var metrics =
                new OccupancyMetrics(480, 60, 300, 15);

        assertEquals(
                315,
                metrics.occupiedMillis()
        );
    }

    @Test
    void shouldCalculateFreeTime() {

        var metrics =
                new OccupancyMetrics(480, 60, 300, 15);

        assertEquals(
                105,
                metrics.freeMillis()
        );
    }

    @Test
    void shouldCalculateOccupancyRate() {

        var metrics =
                new OccupancyMetrics(480, 60, 300, 15);

        assertEquals(

                new BigDecimal("75.00"),

                metrics.occupancyRate()
        );
    }

    @Test
    void shouldReturnNullRateWithoutCapacity() {

        assertNull(
                OccupancyMetrics.empty()
                        .occupancyRate()
        );
    }

    @Test
    void shouldReturnZeroRateWithUnusedCapacity() {

        var metrics =
                new OccupancyMetrics(100, 0, 0, 0);

        assertEquals(

                new BigDecimal("0.00"),

                metrics.occupancyRate()
        );
    }

    @Test
    void shouldRejectNegativeMetrics() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        -1, 0, 0, 0
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        100, -1, 0, 0
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        100, 0, -1, 0
                )
        );

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        100, 0, 0, -1
                )
        );
    }

    @Test
    void shouldRejectBlocksAboveCapacity() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        100, 101, 0, 0
                )
        );
    }

    @Test
    void shouldRejectOccupationAboveNetCapacity() {

        assertThrows(

                IllegalArgumentException.class,

                () -> new OccupancyMetrics(
                        100, 20, 60, 21
                )
        );
    }

    @Test
    void shouldAggregateWeightedOccupancy() {

        var first =
                new OccupancyMetrics(100, 0, 100, 0);

        var second =
                new OccupancyMetrics(300, 0, 0, 0);

        var total =
                first.plus(second);

        assertEquals(
                400,
                total.netCapacityMillis()
        );

        assertEquals(

                new BigDecimal("25.00"),

                total.occupancyRate()
        );
    }

    @Test
    void shouldRoundOccupancyRate() {

        var metrics =
                new OccupancyMetrics(3, 0, 2, 0);

        assertEquals(

                new BigDecimal("66.67"),

                metrics.occupancyRate()
        );
    }
}
