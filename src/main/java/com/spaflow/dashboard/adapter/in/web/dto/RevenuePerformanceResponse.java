package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.RevenueDimension;
import com.spaflow.dashboard.domain.model.RevenueMetrics;
import com.spaflow.dashboard.domain.model.RevenuePerformanceDashboard;
import com.spaflow.dashboard.domain.model.RevenuePerformanceItem;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record RevenuePerformanceResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        String currency,

        String accountingBasis,

        RevenueDimension dimension,

        UUID professionalId,

        UUID serviceId,

        int itemCount,

        MetricsResponse totals,

        List<ItemResponse> items

) {

    public static RevenuePerformanceResponse from(
            RevenuePerformanceDashboard dashboard
    ) {

        return new RevenuePerformanceResponse(

                dashboard.period().from(),

                dashboard.period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                dashboard.currency(),

                "CASH",

                dashboard.dimension(),

                dashboard.professionalId(),

                dashboard.serviceId(),

                dashboard.items().size(),

                MetricsResponse.from(
                        dashboard.totals()
                ),

                dashboard.items().stream()

                        .map(ItemResponse::from)

                        .toList()
        );
    }

    public record ItemResponse(

            UUID id,

            String name,

            MetricsResponse metrics

    ) {

        public static ItemResponse from(
                RevenuePerformanceItem item
        ) {

            return new ItemResponse(

                    item.id(),

                    item.name(),

                    MetricsResponse.from(
                            item.metrics()
                    )
            );
        }
    }

    public record MetricsResponse(

            BigDecimal grossReceipts,

            BigDecimal refunds,

            BigDecimal netReceipts,

            long paymentCount,

            long refundCount,

            long paidAppointments,

            BigDecimal averageReceivedTicket

    ) {

        public static MetricsResponse from(
                RevenueMetrics metrics
        ) {

            return new MetricsResponse(

                    metrics.grossReceipts(),

                    metrics.refunds(),

                    metrics.netReceipts(),

                    metrics.paymentCount(),

                    metrics.refundCount(),

                    metrics.paidAppointments(),

                    metrics.averageReceivedTicket()
            );
        }
    }
}
