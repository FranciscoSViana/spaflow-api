package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.ReceivablesDashboard;

import java.time.Instant;
import java.util.UUID;

public interface ReceivablesDashboardQueryPort {

    ReceivablesDashboard summarize(

            UUID tenantId,

            Instant generatedAt
    );
}
