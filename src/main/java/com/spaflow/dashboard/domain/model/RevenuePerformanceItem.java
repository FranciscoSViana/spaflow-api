package com.spaflow.dashboard.domain.model;

import java.util.Objects;
import java.util.UUID;

public record RevenuePerformanceItem(

        UUID id,

        String name,

        RevenueMetrics metrics

) {

    public RevenuePerformanceItem {

        Objects.requireNonNull(id);

        Objects.requireNonNull(name);

        Objects.requireNonNull(metrics);

        if (name.isBlank()) {

            throw new IllegalArgumentException(
                    "Nome do agrupamento obrigatório."
            );
        }
    }
}
