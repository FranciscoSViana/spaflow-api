package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

public record PerformanceDashboard<T>(

        OperationalDashboardFilter filter,

        ZoneId timezone,

        Instant generatedAt,

        T data

) {

    public PerformanceDashboard {

        Objects.requireNonNull(filter);
        Objects.requireNonNull(timezone);
        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(data);
    }
}
