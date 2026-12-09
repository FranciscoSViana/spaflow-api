package com.spaflow.report.domain.model;

import java.util.Objects;
import java.util.UUID;

public record BookingReportFilter(
        ReportPeriod period,
        UUID serviceId,
        UUID professionalId,
        UUID customerId,
        BookingReportStatus status
) {

    public BookingReportFilter {

        Objects.requireNonNull(period);
    }
}
