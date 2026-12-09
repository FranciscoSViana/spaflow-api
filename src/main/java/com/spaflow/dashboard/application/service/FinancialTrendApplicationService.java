package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.FinancialTrendUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.FinancialTrendQueryPort;
import com.spaflow.dashboard.domain.model.DashboardGranularity;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.FinancialTrend;
import com.spaflow.financial.domain.model.CashFlowSummary;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class FinancialTrendApplicationService
        implements FinancialTrendUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final FinancialTrendQueryPort trendQuery;

    private final DatabaseTimePort databaseTime;

    public FinancialTrendApplicationService(

            DashboardTenantQueryPort tenantQuery,

            FinancialTrendQueryPort trendQuery,

            DatabaseTimePort databaseTime

    ) {

        this.tenantQuery =
                Objects.requireNonNull(tenantQuery);

        this.trendQuery =
                Objects.requireNonNull(trendQuery);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public FinancialTrend summarize(

            UUID tenantId,

            DashboardPeriod period,

            DashboardGranularity granularity

    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(period);
        Objects.requireNonNull(granularity);

        ZoneId timezone = tenantQuery

                .findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant generatedAt = databaseTime.now();

        var query = new FinancialTrendQueryPort.Query(

                tenantId,

                period.fromInclusive(timezone),

                period.toExclusive(timezone),

                timezone,

                granularity
        );

        var buckets = trendQuery.summarize(query);

        var points = completeSeries(

                period,

                granularity,

                timezone,

                buckets
        );

        return new FinancialTrend(

                period,

                granularity,

                timezone,

                generatedAt,

                points
        );
    }

    private List<FinancialTrend.Point> completeSeries(

            DashboardPeriod period,

            DashboardGranularity granularity,

            ZoneId timezone,

            List<FinancialTrendQueryPort.Bucket> buckets

    ) {

        Map<LocalDate, FinancialTrendQueryPort.Bucket>
                indexed = new HashMap<>();

        LocalDate firstBucket =
                granularity.bucketStart(period.from());

        LocalDate lastBucket =
                granularity.bucketStart(period.to());

        for (var bucket : buckets) {

            LocalDate start = bucket.start();

            if (start.isBefore(firstBucket)
                    || start.isAfter(lastBucket)
                    || !start.equals(
                    granularity.bucketStart(start)
            )) {

                throw new IllegalStateException(
                        "Unexpected financial trend bucket"
                );
            }

            if (indexed.putIfAbsent(start, bucket) != null) {

                throw new IllegalStateException(
                        "Duplicate financial trend bucket"
                );
            }
        }

        List<FinancialTrend.Point> points =
                new ArrayList<>();

        LocalDate cursor = firstBucket;

        while (!cursor.isAfter(lastBucket)) {

            LocalDate next =
                    granularity.nextBucket(cursor);

            LocalDate from =
                    cursor.isBefore(period.from())
                            ? period.from()
                            : cursor;

            LocalDate to = next.minusDays(1);

            if (to.isAfter(period.to())) {

                to = period.to();
            }

            var bucket = indexed.getOrDefault(

                    cursor,

                    FinancialTrendQueryPort.Bucket.empty(
                            cursor
                    )
            );

            var cashFlow = new CashFlowSummary(

                    from.atStartOfDay(timezone)
                            .toInstant(),

                    to.plusDays(1)
                            .atStartOfDay(timezone)
                            .toInstant(),

                    bucket.customerPayments(),

                    bucket.customerRefunds(),

                    bucket.expensePayments(),

                    bucket.expenseReversals()
            );

            points.add(
                    new FinancialTrend.Point(
                            from,
                            to,
                            cashFlow
                    )
            );

            cursor = next;
        }

        return List.copyOf(points);
    }
}
