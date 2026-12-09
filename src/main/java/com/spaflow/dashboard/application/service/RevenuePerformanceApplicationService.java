package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.RevenuePerformanceUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.RevenuePerformanceQueryPort;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.RevenueDimension;
import com.spaflow.dashboard.domain.model.RevenuePerformanceDashboard;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class RevenuePerformanceApplicationService
        implements RevenuePerformanceUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final RevenuePerformanceQueryPort revenueQuery;

    private final DatabaseTimePort databaseTime;

    public RevenuePerformanceApplicationService(

            DashboardTenantQueryPort tenantQuery,

            RevenuePerformanceQueryPort revenueQuery,

            DatabaseTimePort databaseTime

    ) {

        this.tenantQuery =
                Objects.requireNonNull(tenantQuery);

        this.revenueQuery =
                Objects.requireNonNull(revenueQuery);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public RevenuePerformanceDashboard summarize(

            UUID tenantId,

            DashboardPeriod period,

            RevenueDimension dimension,

            UUID professionalId,

            UUID serviceId

    ) {

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(period);

        Objects.requireNonNull(dimension);

        var timezone = tenantQuery.findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        var generatedAt = databaseTime.now();

        var query = new RevenuePerformanceQueryPort.Query(

                tenantId,

                period.fromInclusive(timezone),

                period.toExclusive(timezone),

                dimension,

                professionalId,

                serviceId
        );

        var items = revenueQuery.summarize(query);

        return new RevenuePerformanceDashboard(

                period,

                dimension,

                timezone,

                generatedAt,

                professionalId,

                serviceId,

                items
        );
    }
}
