package com.spaflow.dashboard.domain.model;

import java.util.Objects;
import java.util.UUID;

public record OccupancyFilter(
        DashboardPeriod period,
        UUID professionalId
) {

    public OccupancyFilter {

        Objects.requireNonNull(
                period,
                "Período obrigatório."
        );
    }
}
