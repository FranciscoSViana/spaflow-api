package com.spaflow.access.application.port.out;

import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;

public interface PlatformMonitoringQueryPort {

    PlatformTenantSummary summarizeTenants();

    PlatformAuditPage findAuditEvents(
            PlatformAuditQuery query
    );
}
