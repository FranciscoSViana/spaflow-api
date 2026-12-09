package com.spaflow.dashboard.domain.model;

import com.spaflow.financial.domain.model.CashFlowSummary;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

public record FinancialTrend(

        DashboardPeriod period,

        DashboardGranularity granularity,

        ZoneId timezone,

        Instant generatedAt,

        List<Point> points

) {

    public FinancialTrend {

        Objects.requireNonNull(period);
        Objects.requireNonNull(granularity);
        Objects.requireNonNull(timezone);
        Objects.requireNonNull(generatedAt);

        points = List.copyOf(points);

        if (points.isEmpty()) {

            throw new IllegalArgumentException(
                    "Financial trend must contain points"
            );
        }

        LocalDate expectedFrom = period.from();

        for (Point point : points) {

            if (!point.from().equals(expectedFrom)) {

                throw new IllegalArgumentException(
                        "Invalid financial trend sequence"
                );
            }

            LocalDate expectedTo = granularity

                    .nextBucket(
                            granularity.bucketStart(
                                    point.from()
                            )
                    )

                    .minusDays(1);

            if (expectedTo.isAfter(period.to())) {

                expectedTo = period.to();
            }

            if (!point.to().equals(expectedTo)) {

                throw new IllegalArgumentException(
                        "Invalid financial trend bucket"
                );
            }

            if (!point.cashFlow().fromInclusive().equals(
                    point.from()
                            .atStartOfDay(timezone)
                            .toInstant()
            )) {

                throw new IllegalArgumentException(
                        "Invalid financial trend start"
                );
            }

            if (!point.cashFlow().toExclusive().equals(
                    point.to()
                            .plusDays(1)
                            .atStartOfDay(timezone)
                            .toInstant()
            )) {

                throw new IllegalArgumentException(
                        "Invalid financial trend end"
                );
            }

            expectedFrom = point.to().plusDays(1);
        }

        if (!expectedFrom.equals(
                period.to().plusDays(1)
        )) {

            throw new IllegalArgumentException(
                    "Incomplete financial trend"
            );
        }
    }

    public record Point(

            LocalDate from,

            LocalDate to,

            CashFlowSummary cashFlow

    ) {

        public Point {

            Objects.requireNonNull(from);
            Objects.requireNonNull(to);
            Objects.requireNonNull(cashFlow);

            if (to.isBefore(from)) {

                throw new IllegalArgumentException(
                        "Invalid financial trend period"
                );
            }
        }
    }
}
