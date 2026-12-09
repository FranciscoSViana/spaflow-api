package com.spaflow.report.application.port.out;

import com.spaflow.report.domain.model.BookingReportItem;
import com.spaflow.report.domain.model.FinancialReportItem;

import java.time.ZoneId;
import java.util.List;

public interface ReportCsvPort {

    byte[] bookings(
            List<BookingReportItem> items,
            ZoneId timezone
    );

    byte[] financial(
            List<FinancialReportItem> items,
            ZoneId timezone
    );
}
