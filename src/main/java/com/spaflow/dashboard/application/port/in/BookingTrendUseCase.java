package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.BookingTrend;
import com.spaflow.dashboard.domain.model.DashboardGranularity;
import com.spaflow.dashboard.domain.model.OperationalDashboardFilter;

import java.util.UUID;

public interface BookingTrendUseCase {

    BookingTrend summarize(

            UUID tenantId,

            OperationalDashboardFilter filter,

            DashboardGranularity granularity
    );
}
