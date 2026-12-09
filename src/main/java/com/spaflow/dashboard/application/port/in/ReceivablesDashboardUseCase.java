package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.ReceivablesDashboard;

import java.util.UUID;

public interface ReceivablesDashboardUseCase {

    ReceivablesDashboard summarize(UUID tenantId);
}
