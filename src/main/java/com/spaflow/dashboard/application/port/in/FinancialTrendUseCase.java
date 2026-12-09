package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.DashboardGranularity;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.FinancialTrend;

import java.util.UUID;

public interface FinancialTrendUseCase {

    FinancialTrend summarize(

            UUID tenantId,

            DashboardPeriod period,

            DashboardGranularity granularity
    );
}
