package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import com.spaflow.dashboard.domain.model.OperationalDashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public record OperationalDashboardResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        UUID professionalId,

        UUID serviceId,

        BookingIndicators bookings

) {

    public static OperationalDashboardResponse from(
            OperationalDashboard dashboard
    ) {

        return new OperationalDashboardResponse(

                dashboard.filter()
                        .period()
                        .from(),

                dashboard.filter()
                        .period()
                        .to(),

                dashboard.timezone()
                        .getId(),

                dashboard.generatedAt(),

                dashboard.filter()
                        .professionalId(),

                dashboard.filter()
                        .serviceId(),

                BookingIndicators.from(

                        dashboard.bookings(),

                        dashboard.upcomingBookings()
                )
        );
    }

    public record BookingIndicators(

            long total,

            long pendingConfirmation,

            long confirmed,

            long completed,

            long cancelled,

            long noShow,

            long expired,

            long upcoming,

            BigDecimal completionRate,

            BigDecimal cancellationRate,

            BigDecimal noShowRate,

            BigDecimal expirationRate

    ) {

        public static BookingIndicators from(

                BookingStatusSummary summary,

                long upcoming

        ) {

            return new BookingIndicators(

                    summary.total(),

                    summary.pendingConfirmation(),

                    summary.confirmed(),

                    summary.completed(),

                    summary.cancelled(),

                    summary.noShow(),

                    summary.expired(),

                    upcoming,

                    summary.completionRate(),

                    summary.cancellationRate(),

                    summary.noShowRate(),

                    summary.expirationRate()
            );
        }
    }
}
