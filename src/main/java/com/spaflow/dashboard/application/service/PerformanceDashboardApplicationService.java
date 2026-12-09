package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.PerformanceDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.PerformanceDashboardQueryPort;
import com.spaflow.dashboard.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import java.util.function.Function;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class PerformanceDashboardApplicationService implements PerformanceDashboardUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final PerformanceDashboardQueryPort query;

    private final DatabaseTimePort databaseTime;

    public PerformanceDashboardApplicationService(

            DashboardTenantQueryPort tenantQuery,

            PerformanceDashboardQueryPort query,

            DatabaseTimePort databaseTime

    ) {

        this.tenantQuery =
                Objects.requireNonNull(tenantQuery);

        this.query =
                Objects.requireNonNull(query);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public PerformanceDashboard<List<PerformanceItem>>
    summarizeServices(

            UUID tenantId,

            OperationalDashboardFilter filter

    ) {

        return execute(

                tenantId,

                filter,

                request -> List.copyOf(
                        query.summarizeServices(request)
                )
        );
    }

    @Override
    public PerformanceDashboard<List<PerformanceItem>>
    summarizeProfessionals(

            UUID tenantId,

            OperationalDashboardFilter filter

    ) {

        return execute(

                tenantId,

                filter,

                request -> List.copyOf(
                        query.summarizeProfessionals(request)
                )
        );
    }

    @Override
    public PerformanceDashboard<CustomerPerformanceSummary>
    summarizeCustomers(

            UUID tenantId,

            DashboardPeriod period

    ) {

        return execute(

                tenantId,

                new OperationalDashboardFilter(
                        period,
                        null,
                        null
                ),

                query::summarizeCustomers
        );
    }

    @Override
    public PerformanceDashboard<List<BookingDemandItem>>
    summarizeDemand(

            UUID tenantId,

            OperationalDashboardFilter filter

    ) {

        return execute(

                tenantId,

                filter,

                request -> completeDemand(
                        query.summarizeDemand(request)
                )
        );
    }

    private <T> PerformanceDashboard<T> execute(

            UUID tenantId,

            OperationalDashboardFilter filter,

            Function<
                    PerformanceDashboardQueryPort.Query,
                    T
                    > operation

    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(filter);
        Objects.requireNonNull(operation);

        ZoneId timezone = tenantQuery

                .findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant generatedAt = databaseTime.now();

        var request = new PerformanceDashboardQueryPort.Query(

                tenantId,

                filter.period().fromInclusive(timezone),

                filter.period().toExclusive(timezone),

                timezone,

                filter.professionalId(),

                filter.serviceId()
        );

        T result = operation.apply(request);

        return new PerformanceDashboard<>(

                filter,

                timezone,

                generatedAt,

                result
        );
    }

    private List<BookingDemandItem> completeDemand(
            List<BookingDemandItem> items
    ) {

        Objects.requireNonNull(items);

        Map<DemandKey, BookingDemandItem> indexed =
                new HashMap<>();

        for (BookingDemandItem item : items) {

            DemandKey key = new DemandKey(

                    item.dayOfWeek(),

                    item.hour()
            );

            if (indexed.putIfAbsent(key, item) != null) {

                throw new IllegalStateException(
                        "Duplicate booking demand bucket"
                );
            }
        }

        List<BookingDemandItem> result =
                new ArrayList<>(168);

        for (DayOfWeek day : DayOfWeek.values()) {

            for (int hour = 0; hour < 24; hour++) {

                DemandKey key =
                        new DemandKey(day, hour);

                result.add(

                        indexed.getOrDefault(

                                key,

                                BookingDemandItem.empty(
                                        day,
                                        hour
                                )
                        )
                );
            }
        }

        return List.copyOf(result);
    }

    private record DemandKey(

            DayOfWeek dayOfWeek,

            int hour

    ) {
    }
}
