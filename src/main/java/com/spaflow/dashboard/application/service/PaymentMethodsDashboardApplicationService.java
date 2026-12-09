package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.PaymentMethodsDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.PaymentMethodsDashboardQueryPort;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.PaymentMethodsDashboard;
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
public class PaymentMethodsDashboardApplicationService
        implements PaymentMethodsDashboardUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final PaymentMethodsDashboardQueryPort query;

    private final DatabaseTimePort databaseTime;

    public PaymentMethodsDashboardApplicationService(

            DashboardTenantQueryPort tenantQuery,

            PaymentMethodsDashboardQueryPort query,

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
    public PaymentMethodsDashboard summarize(

            UUID tenantId,

            DashboardPeriod period

    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(period);

        ZoneId timezone = tenantQuery

                .findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        Instant generatedAt = databaseTime.now();

        var methods = query.summarize(

                tenantId,

                period.fromInclusive(timezone),

                period.toExclusive(timezone)
        );

        return new PaymentMethodsDashboard(

                period,

                timezone,

                generatedAt,

                methods
        );
    }
}
