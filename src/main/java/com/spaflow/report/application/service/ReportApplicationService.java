package com.spaflow.report.application.service;

import com.spaflow.report.application.port.in.ReportUseCase;
import com.spaflow.report.application.port.out.ReportCsvPort;
import com.spaflow.report.application.port.out.ReportQueryPort;
import com.spaflow.report.application.port.out.ReportTenantQueryPort;
import com.spaflow.report.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class ReportApplicationService implements ReportUseCase {

    public static final int MAX_EXPORT_ROWS = 10_000;

    private final ReportTenantQueryPort tenantQuery;

    private final ReportQueryPort query;

    private final ReportCsvPort csv;

    private final DatabaseTimePort databaseTime;

    public ReportApplicationService(
            ReportTenantQueryPort tenantQuery,
            ReportQueryPort query,
            ReportCsvPort csv,
            DatabaseTimePort databaseTime
    ) {

        this.tenantQuery = Objects.requireNonNull(tenantQuery);

        this.query = Objects.requireNonNull(query);

        this.csv = Objects.requireNonNull(csv);

        this.databaseTime = Objects.requireNonNull(databaseTime);
    }

    @Override
    public ReportPage<BookingReportItem> bookings(
            UUID tenantId,
            BookingReportFilter filter,
            ReportPagination pagination
    ) {

        Objects.requireNonNull(filter);
        Objects.requireNonNull(pagination);

        var context = context(tenantId, filter.period());

        long total = query.countBookings(
                context.queryContext(),
                filter
        );

        var items = query.findBookings(
                context.queryContext(),
                filter,
                pagination.offset(),
                pagination.size()
        );

        return ReportPage.of(
                filter.period(),
                context.timezone().getId(),
                context.generatedAt(),
                pagination,
                total,
                items
        );
    }

    @Override
    public ReportPage<FinancialReportItem> financial(
            UUID tenantId,
            FinancialReportFilter filter,
            ReportPagination pagination
    ) {

        Objects.requireNonNull(filter);
        Objects.requireNonNull(pagination);

        var context = context(tenantId, filter.period());

        long total = query.countFinancial(
                context.queryContext(),
                filter
        );

        var items = query.findFinancial(
                context.queryContext(),
                filter,
                pagination.offset(),
                pagination.size()
        );

        return ReportPage.of(
                filter.period(),
                context.timezone().getId(),
                context.generatedAt(),
                pagination,
                total,
                items
        );
    }

    @Override
    public byte[] exportBookings(
            UUID tenantId,
            BookingReportFilter filter
    ) {

        Objects.requireNonNull(filter);

        var context = context(tenantId, filter.period());

        var items = query.findBookings(
                context.queryContext(),
                filter,
                0,
                MAX_EXPORT_ROWS + 1
        );

        validateExportSize(items.size());

        return csv.bookings(
                items,
                context.timezone()
        );
    }

    @Override
    public byte[] exportFinancial(
            UUID tenantId,
            FinancialReportFilter filter
    ) {

        Objects.requireNonNull(filter);

        var context = context(tenantId, filter.period());

        var items = query.findFinancial(
                context.queryContext(),
                filter,
                0,
                MAX_EXPORT_ROWS + 1
        );

        validateExportSize(items.size());

        return csv.financial(
                items,
                context.timezone()
        );
    }

    private ExecutionContext context(
            UUID tenantId,
            ReportPeriod period
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(period);

        ZoneId timezone = tenantQuery.findTimezone(tenantId)
                .orElseThrow(
                        ReportTenantUnavailableException::new
                );

        var queryContext = new ReportQueryPort.QueryContext(
                tenantId,
                period.fromInclusive(timezone),
                period.toExclusive(timezone)
        );

        return new ExecutionContext(
                queryContext,
                timezone,
                databaseTime.now()
        );
    }

    private void validateExportSize(int size) {

        if (size > MAX_EXPORT_ROWS) {

            throw new ReportExportLimitExceededException(
                    MAX_EXPORT_ROWS
            );
        }
    }

    private record ExecutionContext(
            ReportQueryPort.QueryContext queryContext,
            ZoneId timezone,
            Instant generatedAt
    ) {
    }
}
