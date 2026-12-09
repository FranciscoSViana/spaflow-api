package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

public record BookingTrend(

        OperationalDashboardFilter filter,

        DashboardGranularity granularity,

        ZoneId timezone,

        Instant generatedAt,

        List<BookingTrendPoint> points

) {

    public BookingTrend {

        Objects.requireNonNull(filter);

        Objects.requireNonNull(granularity);

        Objects.requireNonNull(timezone);

        Objects.requireNonNull(generatedAt);

        points = List.copyOf(
                Objects.requireNonNull(points)
        );

        if (points.isEmpty()) {

            throw new IllegalArgumentException(
                    "A série temporal não pode estar vazia."
            );
        }

        LocalDate expectedFrom =
                filter.period().from();

        LocalDate periodEnd =
                filter.period().to();

        for (BookingTrendPoint point : points) {

            if (!point.from().equals(expectedFrom)
                    || point.to().isAfter(periodEnd)) {

                throw new IllegalArgumentException(
                        "Série temporal inconsistente."
                );
            }

            LocalDate expectedTo = granularity
                    .nextBucket(
                            granularity.bucketStart(
                                    point.from()
                            )
                    )
                    .minusDays(1);

            if (expectedTo.isAfter(periodEnd)) {

                expectedTo = periodEnd;
            }

            if (!point.to().equals(expectedTo)) {

                throw new IllegalArgumentException(
                        "Agrupamento temporal inconsistente."
                );
            }

            expectedFrom =
                    point.to().plusDays(1);
        }

        if (!expectedFrom.equals(
                periodEnd.plusDays(1)
        )) {

            throw new IllegalArgumentException(
                    "A série não cobre todo o período."
            );
        }
    }
}
