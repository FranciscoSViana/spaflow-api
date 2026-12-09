package com.spaflow.dashboard.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

public enum DashboardGranularity {

    DAY,
    WEEK,
    MONTH;

    public LocalDate bucketStart(LocalDate date) {

        Objects.requireNonNull(date);

        return switch (this) {

            case DAY -> date;

            case WEEK -> date.with(
                    TemporalAdjusters.previousOrSame(
                            DayOfWeek.MONDAY
                    )
            );

            case MONTH -> date.withDayOfMonth(1);
        };
    }

    public LocalDate nextBucket(LocalDate bucketStart) {

        Objects.requireNonNull(bucketStart);

        return switch (this) {

            case DAY -> bucketStart.plusDays(1);

            case WEEK -> bucketStart.plusWeeks(1);

            case MONTH -> bucketStart.plusMonths(1);
        };
    }
}
