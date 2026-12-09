package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.OccupancyDashboard;
import com.spaflow.dashboard.domain.model.OccupancyFilter;

import java.util.UUID;

public interface OccupancyDashboardUseCase {

    OccupancyDashboard summarize(

            UUID tenantId,

            OccupancyFilter filter
    );
}
