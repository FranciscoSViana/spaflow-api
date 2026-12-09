package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.OperationalDashboard;
import com.spaflow.dashboard.domain.model.OperationalDashboardFilter;

import java.util.UUID;

public interface OperationalDashboardUseCase {

    OperationalDashboard summarize(

            UUID tenantId,

            OperationalDashboardFilter filter

    );
}
