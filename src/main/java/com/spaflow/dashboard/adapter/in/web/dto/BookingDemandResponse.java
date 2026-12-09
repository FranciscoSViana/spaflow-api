package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.BookingDemandItem;
import com.spaflow.dashboard.domain.model.PerformanceDashboard;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record BookingDemandResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        UUID professionalId,

        UUID serviceId,

        long totalBookings,

        List<ItemResponse> items

) {

    public static BookingDemandResponse from(
            PerformanceDashboard<List<BookingDemandItem>> dashboard
    ) {

        var filter = dashboard.filter();

        long totalBookings = dashboard.data()

                .stream()

                .mapToLong(
                        item -> item.bookings().total()
                )

                .sum();

        return new BookingDemandResponse(

                filter.period().from(),

                filter.period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                filter.professionalId(),

                filter.serviceId(),

                totalBookings,

                dashboard.data()
                        .stream()
                        .map(ItemResponse::from)
                        .toList()
        );
    }

    public record ItemResponse(

            DayOfWeek dayOfWeek,

            int isoDayOfWeek,

            int hour,

            PerformanceBookingIndicators bookings

    ) {

        public static ItemResponse from(
                BookingDemandItem item
        ) {

            return new ItemResponse(

                    item.dayOfWeek(),

                    item.dayOfWeek().getValue(),

                    item.hour(),

                    PerformanceBookingIndicators.from(
                            item.bookings()
                    )
            );
        }
    }
}
