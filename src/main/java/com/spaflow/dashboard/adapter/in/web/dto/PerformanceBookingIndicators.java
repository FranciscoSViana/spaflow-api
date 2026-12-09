package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.BookingStatusSummary;

import java.math.BigDecimal;

public record PerformanceBookingIndicators(

        long total,

        long pendingConfirmation,

        long confirmed,

        long completed,

        long cancelled,

        long noShow,

        long expired,

        BigDecimal completionRate,

        BigDecimal cancellationRate,

        BigDecimal noShowRate

) {

    public static PerformanceBookingIndicators from(
            BookingStatusSummary bookings
    ) {

        return new PerformanceBookingIndicators(

                bookings.total(),

                bookings.pendingConfirmation(),

                bookings.confirmed(),

                bookings.completed(),

                bookings.cancelled(),

                bookings.noShow(),

                bookings.expired(),

                bookings.completionRate(),

                bookings.cancellationRate(),

                bookings.noShowRate()
        );
    }
}
