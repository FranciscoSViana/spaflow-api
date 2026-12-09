package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.OperationalDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.OperationalDashboardQueryPort;
import com.spaflow.dashboard.domain.model.OperationalDashboard;
import com.spaflow.dashboard.domain.model.OperationalDashboardFilter;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class OperationalDashboardApplicationService
        implements OperationalDashboardUseCase {

    private final DashboardTenantQueryPort tenants;

    private final OperationalDashboardQueryPort queries;

    private final DatabaseTimePort databaseTime;

    public OperationalDashboardApplicationService(

            DashboardTenantQueryPort tenants,

            OperationalDashboardQueryPort queries,

            DatabaseTimePort databaseTime

    ) {

        this.tenants =
                Objects.requireNonNull(tenants);

        this.queries =
                Objects.requireNonNull(queries);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public OperationalDashboard summarize(

            UUID tenantId,

            OperationalDashboardFilter filter

    ) {

        Objects.requireNonNull(tenantId);

        Objects.requireNonNull(filter);

        ZoneId timezone = tenants
                .findTimezone(tenantId)
                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant referenceTime = databaseTime.now();

        Instant fromInclusive = filter
                .period()
                .fromInclusive(timezone);

        Instant toExclusive = filter
                .period()
                .toExclusive(timezone);

        OperationalDashboardQueryPort.Query query =
                new OperationalDashboardQueryPort.Query(

                        tenantId,

                        fromInclusive,

                        toExclusive,

                        referenceTime,

                        filter.professionalId(),

                        filter.serviceId()
                );

        OperationalDashboardQueryPort.Summary summary =
                queries.summarize(query);

        return new OperationalDashboard(

                filter,

                timezone,

                referenceTime,

                summary.bookings(),

                summary.upcomingBookings()
        );
    }
}
