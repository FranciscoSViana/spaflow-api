package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.OccupancyDashboard;
import com.spaflow.dashboard.domain.model.OccupancyMetrics;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record OccupancyDashboardResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        String capacityBasis,

        UUID professionalId,

        int professionalCount,

        MetricsResponse totals,

        List<ProfessionalResponse> professionals

) {

    public static OccupancyDashboardResponse from(
            OccupancyDashboard dashboard
    ) {

        return new OccupancyDashboardResponse(

                dashboard.filter().period().from(),

                dashboard.filter().period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                "CURRENT_SCHEDULE_PROJECTION",

                dashboard.filter().professionalId(),

                dashboard.professionals().size(),

                MetricsResponse.from(
                        dashboard.totals()
                ),

                dashboard.professionals()
                        .stream()
                        .map(ProfessionalResponse::from)
                        .toList()
        );
    }

    public record ProfessionalResponse(

            UUID professionalId,

            MetricsResponse metrics

    ) {

        public static ProfessionalResponse from(
                OccupancyDashboard.ProfessionalOccupancy professional
        ) {

            return new ProfessionalResponse(

                    professional.professionalId(),

                    MetricsResponse.from(
                            professional.metrics()
                    )
            );
        }
    }

    public record MetricsResponse(

            BigDecimal grossCapacityMinutes,

            BigDecimal blockedMinutes,

            BigDecimal netCapacityMinutes,

            BigDecimal reservedMinutes,

            BigDecimal completedMinutes,

            BigDecimal occupiedMinutes,

            BigDecimal freeMinutes,

            BigDecimal occupancyRate

    ) {

        public static MetricsResponse from(
                OccupancyMetrics metrics
        ) {

            return new MetricsResponse(

                    minutes(metrics.grossCapacityMillis()),

                    minutes(metrics.blockedMillis()),

                    minutes(metrics.netCapacityMillis()),

                    minutes(metrics.reservedMillis()),

                    minutes(metrics.completedMillis()),

                    minutes(metrics.occupiedMillis()),

                    minutes(metrics.freeMillis()),

                    metrics.occupancyRate()
            );
        }

        private static BigDecimal minutes(long millis) {

            return BigDecimal.valueOf(millis)

                    .divide(

                            BigDecimal.valueOf(60_000),

                            2,

                            RoundingMode.HALF_UP
                    );
        }
    }
}
