package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.BookingTrend;
import com.spaflow.dashboard.domain.model.BookingTrendPoint;
import com.spaflow.dashboard.domain.model.DashboardGranularity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record BookingTrendResponse(

        LocalDate from,

        LocalDate to,

        DashboardGranularity granularity,

        String timezone,

        Instant generatedAt,

        UUID professionalId,

        UUID serviceId,

        List<PointResponse> points

) {

    public static BookingTrendResponse from(
            BookingTrend trend
    ) {

        return new BookingTrendResponse(

                trend.filter()
                        .period()
                        .from(),

                trend.filter()
                        .period()
                        .to(),

                trend.granularity(),

                trend.timezone()
                        .getId(),

                trend.generatedAt(),

                trend.filter()
                        .professionalId(),

                trend.filter()
                        .serviceId(),

                trend.points()
                        .stream()
                        .map(PointResponse::from)
                        .toList()
        );
    }

    public record PointResponse(

            LocalDate from,

            LocalDate to,

            long total,

            long pendingConfirmation,

            long confirmed,

            long completed,

            long cancelled,

            long noShow,

            long expired

    ) {

        public static PointResponse from(
                BookingTrendPoint point
        ) {

            var bookings = point.bookings();

            return new PointResponse(

                    point.from(),

                    point.to(),

                    bookings.total(),

                    bookings.pendingConfirmation(),

                    bookings.confirmed(),

                    bookings.completed(),

                    bookings.cancelled(),

                    bookings.noShow(),

                    bookings.expired()
            );
        }
    }
}
