package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.*;

import java.util.List;
import java.util.UUID;

public interface PerformanceDashboardUseCase {

    PerformanceDashboard<List<PerformanceItem>>
    summarizeServices(

            UUID tenantId,

            OperationalDashboardFilter filter
    );

    PerformanceDashboard<List<PerformanceItem>>
    summarizeProfessionals(

            UUID tenantId,

            OperationalDashboardFilter filter
    );

    PerformanceDashboard<CustomerPerformanceSummary>
    summarizeCustomers(

            UUID tenantId,

            DashboardPeriod period
    );

    PerformanceDashboard<List<BookingDemandItem>>
    summarizeDemand(

            UUID tenantId,

            OperationalDashboardFilter filter
    );
}
