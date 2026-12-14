package com.spaflow.access.application.port.in;

import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;
import org.springframework.security.core.Authentication;

public interface PlatformMonitoringUseCase {

    PlatformTenantSummary summarizeTenants(
            Authentication authentication
    );

    PlatformAuditPage findAuditEvents(
            Authentication authentication,
            PlatformAuditQuery query
    );
}
