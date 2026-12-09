package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.RevenueDimension;
import com.spaflow.dashboard.domain.model.RevenuePerformanceDashboard;

import java.util.UUID;

public interface RevenuePerformanceUseCase {

    RevenuePerformanceDashboard summarize(

            UUID tenantId,

            DashboardPeriod period,

            RevenueDimension dimension,

            UUID professionalId,

            UUID serviceId
    );
}
