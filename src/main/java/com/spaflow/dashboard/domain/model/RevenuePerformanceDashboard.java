package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record RevenuePerformanceDashboard(

        DashboardPeriod period,

        RevenueDimension dimension,

        ZoneId timezone,

        Instant generatedAt,

        UUID professionalId,

        UUID serviceId,

        List<RevenuePerformanceItem> items

) {

    public RevenuePerformanceDashboard {

        Objects.requireNonNull(period);

        Objects.requireNonNull(dimension);

        Objects.requireNonNull(timezone);

        Objects.requireNonNull(generatedAt);

        items = List.copyOf(items);

        var identifiers = new HashSet<UUID>();

        for (var item : items) {

            if (!identifiers.add(item.id())) {

                throw new IllegalArgumentException(
                        "Agrupamento financeiro duplicado."
                );
            }

            if (dimension == RevenueDimension.SERVICE
                    && serviceId != null
                    && !serviceId.equals(item.id())) {

                throw new IllegalArgumentException(
                        "Agrupamento de serviço incompatível."
                );
            }

            if (dimension == RevenueDimension.PROFESSIONAL
                    && professionalId != null
                    && !professionalId.equals(item.id())) {

                throw new IllegalArgumentException(
                        "Agrupamento de profissional incompatível."
                );
            }
        }
    }

    public RevenueMetrics totals() {

        return items.stream()

                .map(RevenuePerformanceItem::metrics)

                .reduce(
                        RevenueMetrics.empty(),
                        RevenueMetrics::plus
                );
    }

    public String currency() {

        return "BRL";
    }
}
