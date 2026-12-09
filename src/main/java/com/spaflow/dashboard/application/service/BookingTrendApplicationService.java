package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.BookingTrendUseCase;
import com.spaflow.dashboard.application.port.out.BookingTrendQueryPort;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.domain.model.*;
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
public class BookingTrendApplicationService implements BookingTrendUseCase {

    private final DashboardTenantQueryPort tenants;

    private final BookingTrendQueryPort queries;

    private final DatabaseTimePort databaseTime;

    public BookingTrendApplicationService(

            DashboardTenantQueryPort tenants,

            BookingTrendQueryPort queries,

            DatabaseTimePort databaseTime

    ) {

        this.tenants =
                Objects.requireNonNull(tenants);

        this.queries =
                Objects.requireNonNull(queries);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public BookingTrend summarize(

            UUID tenantId,

            OperationalDashboardFilter filter,

            DashboardGranularity granularity

    ) {

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(filter);

        Objects.requireNonNull(granularity);

        ZoneId timezone = tenants

                .findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant referenceTime =
                databaseTime.now();

        Instant fromInclusive = filter
                .period()
                .fromInclusive(timezone);

        Instant toExclusive = filter
                .period()
                .toExclusive(timezone);

        BookingTrendQueryPort.Query query =
                new BookingTrendQueryPort.Query(

                        tenantId,

                        fromInclusive,

                        toExclusive,

                        timezone,

                        granularity,

                        filter.professionalId(),

                        filter.serviceId()
                );

        List<BookingTrendQueryPort.Bucket> buckets =
                queries.summarize(query);

        List<BookingTrendPoint> points =
                completeSeries(
                        filter,
                        granularity,
                        buckets
                );

        return new BookingTrend(

                filter,

                granularity,

                timezone,

                referenceTime,

                points
        );
    }

    private List<BookingTrendPoint> completeSeries(

            OperationalDashboardFilter filter,

            DashboardGranularity granularity,

            List<BookingTrendQueryPort.Bucket> buckets

    ) {

        Map<LocalDate, BookingStatusSummary> indexed =
                new HashMap<>();

        LocalDate from =
                filter.period().from();

        LocalDate to =
                filter.period().to();

        LocalDate firstBucket =
                granularity.bucketStart(from);

        LocalDate lastBucket =
                granularity.bucketStart(to);

        for (BookingTrendQueryPort.Bucket bucket : buckets) {

            LocalDate start = bucket.start();

            if (start.isBefore(firstBucket)
                    || start.isAfter(lastBucket)
                    || !start.equals(
                    granularity.bucketStart(start)
            )) {

                throw new IllegalStateException(
                        "Agrupamento retornado fora do período."
                );
            }

            BookingStatusSummary previous =
                    indexed.putIfAbsent(
                            start,
                            bucket.bookings()
                    );

            if (previous != null) {

                throw new IllegalStateException(
                        "Agrupamento temporal duplicado."
                );
            }
        }

        List<BookingTrendPoint> points =
                new ArrayList<>();

        LocalDate cursor = firstBucket;

        while (!cursor.isAfter(lastBucket)) {

            LocalDate next =
                    granularity.nextBucket(cursor);

            LocalDate effectiveFrom =
                    cursor.isBefore(from)
                            ? from
                            : cursor;

            LocalDate bucketEnd =
                    next.minusDays(1);

            LocalDate effectiveTo =
                    bucketEnd.isAfter(to)
                            ? to
                            : bucketEnd;

            BookingStatusSummary summary =
                    indexed.getOrDefault(

                            cursor,

                            BookingStatusSummary.empty()
                    );

            points.add(

                    new BookingTrendPoint(

                            effectiveFrom,

                            effectiveTo,

                            summary
                    )
            );

            cursor = next;
        }

        return List.copyOf(points);
    }
}
