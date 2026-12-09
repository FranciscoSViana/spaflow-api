package com.spaflow.dashboard.domain.model;

import java.util.Objects;
import java.util.UUID;

public record OperationalDashboardFilter(

        DashboardPeriod period,

        UUID professionalId,

        UUID serviceId

) {

    public OperationalDashboardFilter {

        Objects.requireNonNull(
                period,
                "Período obrigatório."
        );
    }
}
