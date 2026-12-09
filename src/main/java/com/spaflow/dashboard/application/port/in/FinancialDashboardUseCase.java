package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.FinancialDashboard;

import java.util.UUID;

public interface FinancialDashboardUseCase {

    FinancialDashboard summarize(

            UUID tenantId,

            DashboardPeriod period
    );
}
