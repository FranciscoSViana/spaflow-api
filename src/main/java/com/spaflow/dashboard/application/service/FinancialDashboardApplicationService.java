package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.in.FinancialDashboardUseCase;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.FinancialDashboard;
import com.spaflow.financial.application.port.in.CashFlowQueryUseCase;
import com.spaflow.financial.domain.model.CashFlowSummary;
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
public class FinancialDashboardApplicationService
        implements FinancialDashboardUseCase {

    private final DashboardTenantQueryPort tenantQuery;

    private final CashFlowQueryUseCase cashFlowQuery;

    private final DatabaseTimePort databaseTime;

    public FinancialDashboardApplicationService(

            DashboardTenantQueryPort tenantQuery,

            CashFlowQueryUseCase cashFlowQuery,

            DatabaseTimePort databaseTime

    ) {

        this.tenantQuery =
                Objects.requireNonNull(tenantQuery);

        this.cashFlowQuery =
                Objects.requireNonNull(cashFlowQuery);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public FinancialDashboard summarize(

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

        Instant fromInclusive =
                period.fromInclusive(timezone);

        Instant toExclusive =
                period.toExclusive(timezone);

        CashFlowSummary cashFlow =
                cashFlowQuery.summarize(

                        tenantId,

                        fromInclusive,

                        toExclusive
                );

        return new FinancialDashboard(

                period,

                timezone,

                generatedAt,

                cashFlow
        );
    }
}
