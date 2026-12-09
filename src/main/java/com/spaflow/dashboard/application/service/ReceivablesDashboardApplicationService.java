package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.ReceivablesDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.ReceivablesDashboardQueryPort;
import com.spaflow.dashboard.domain.model.ReceivablesDashboard;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class ReceivablesDashboardApplicationService
        implements ReceivablesDashboardUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final ReceivablesDashboardQueryPort query;

    private final DatabaseTimePort databaseTime;

    public ReceivablesDashboardApplicationService(

            DashboardTenantQueryPort tenantQuery,

            ReceivablesDashboardQueryPort query,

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
    public ReceivablesDashboard summarize(UUID tenantId) {

        Objects.requireNonNull(tenantId);

        tenantQuery.findTimezone(tenantId)

                .orElseThrow(
                        DashboardTenantUnavailableException::new
                );

        return query.summarize(

                tenantId,

                databaseTime.now()
        );
    }
}
