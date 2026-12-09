package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.PerformanceDashboard;
import com.spaflow.dashboard.domain.model.PerformanceItem;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record PerformanceDashboardResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        UUID professionalId,

        UUID serviceId,

        int itemCount,

        List<ItemResponse> items

) {

    public static PerformanceDashboardResponse from(
            PerformanceDashboard<List<PerformanceItem>> dashboard
    ) {

        var filter = dashboard.filter();

        return new PerformanceDashboardResponse(

                filter.period().from(),

                filter.period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                filter.professionalId(),

                filter.serviceId(),

                dashboard.data().size(),

                dashboard.data()
                        .stream()
                        .map(ItemResponse::from)
                        .toList()
        );
    }

    public record ItemResponse(

            UUID id,

            String name,

            long completedMinutes,

            PerformanceBookingIndicators bookings

    ) {

        public static ItemResponse from(
                PerformanceItem item
        ) {

            return new ItemResponse(

                    item.id(),

                    item.name(),

                    item.completedMinutes(),

                    PerformanceBookingIndicators.from(
                            item.bookings()
                    )
            );
        }
    }
}
