package com.spaflow.report.application.port.out;

import com.spaflow.report.domain.model.BookingReportFilter;
import com.spaflow.report.domain.model.BookingReportItem;
import com.spaflow.report.domain.model.FinancialReportFilter;
import com.spaflow.report.domain.model.FinancialReportItem;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public interface ReportQueryPort {

    long countBookings(
            QueryContext context,
            BookingReportFilter filter
    );

    List<BookingReportItem> findBookings(
            QueryContext context,
            BookingReportFilter filter,
            long offset,
            int limit
    );

    long countFinancial(
            QueryContext context,
            FinancialReportFilter filter
    );

    List<FinancialReportItem> findFinancial(
            QueryContext context,
            FinancialReportFilter filter,
            long offset,
            int limit
    );

    record QueryContext(
            UUID tenantId,
            Instant fromInclusive,
            Instant toExclusive
    ) {

        public QueryContext {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(fromInclusive);
            Objects.requireNonNull(toExclusive);

            if (!fromInclusive.isBefore(toExclusive)) {

                throw new IllegalArgumentException(
                        "Intervalo de consulta inválido."
                );
            }
        }
    }
}
