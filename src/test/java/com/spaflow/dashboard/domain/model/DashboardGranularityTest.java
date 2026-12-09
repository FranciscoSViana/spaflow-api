package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DashboardGranularityTest {

    @Test
    void shouldKeepDateForDailyGranularity() {

        LocalDate date =
                LocalDate.of(2026, 12, 8);

        assertEquals(
                date,
                DashboardGranularity.DAY.bucketStart(date)
        );
    }

    @Test
    void shouldStartWeekOnMonday() {

        assertEquals(

                LocalDate.of(2026, 12, 7),

                DashboardGranularity.WEEK.bucketStart(
                        LocalDate.of(2026, 12, 10)
                )
        );
    }

    @Test
    void shouldHandleWeekAcrossYears() {

        assertEquals(

                LocalDate.of(2026, 12, 28),

                DashboardGranularity.WEEK.bucketStart(
                        LocalDate.of(2027, 1, 1)
                )
        );
    }

    @Test
    void shouldStartMonthOnFirstDay() {

        assertEquals(

                LocalDate.of(2026, 12, 1),

                DashboardGranularity.MONTH.bucketStart(
                        LocalDate.of(2026, 12, 20)
                )
        );
    }

    @Test
    void shouldAdvanceDailyBucket() {

        assertEquals(

                LocalDate.of(2027, 1, 1),

                DashboardGranularity.DAY.nextBucket(
                        LocalDate.of(2026, 12, 31)
                )
        );
    }

    @Test
    void shouldAdvanceWeeklyBucket() {

        assertEquals(

                LocalDate.of(2027, 1, 4),

                DashboardGranularity.WEEK.nextBucket(
                        LocalDate.of(2026, 12, 28)
                )
        );
    }

    @Test
    void shouldAdvanceMonthlyBucket() {

        assertEquals(

                LocalDate.of(2027, 1, 1),

                DashboardGranularity.MONTH.nextBucket(
                        LocalDate.of(2026, 12, 1)
                )
        );
    }

    @Test
    void shouldRejectNullDate() {

        assertThrows(

                NullPointerException.class,

                () -> DashboardGranularity.DAY
                        .bucketStart(null)
        );
    }
}
