package com.spaflow.report.application.port.in;

import com.spaflow.report.domain.model.*;

import java.util.UUID;

public interface ReportUseCase {

    ReportPage<BookingReportItem> bookings(
            UUID tenantId,
            BookingReportFilter filter,
            ReportPagination pagination
    );

    ReportPage<FinancialReportItem> financial(
            UUID tenantId,
            FinancialReportFilter filter,
            ReportPagination pagination
    );

    byte[] exportBookings(
            UUID tenantId,
            BookingReportFilter filter
    );

    byte[] exportFinancial(
            UUID tenantId,
            FinancialReportFilter filter
    );
}
