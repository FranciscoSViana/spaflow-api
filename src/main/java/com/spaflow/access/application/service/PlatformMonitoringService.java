package com.spaflow.access.application.service;

import com.spaflow.access.application.port.in.PlatformMonitoringUseCase;
import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.application.port.out.PlatformMonitoringQueryPort;
import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PlatformMonitoringService
        implements PlatformMonitoringUseCase {

    private final AccessQueryAuthorizationPort authorization;

    private final PlatformMonitoringQueryPort queries;

    public PlatformMonitoringService(
            AccessQueryAuthorizationPort authorization,
            PlatformMonitoringQueryPort queries
    ) {

        this.authorization = authorization;

        this.queries = queries;
    }

    @Override
    @Transactional(readOnly = true)
    public PlatformTenantSummary summarizeTenants(
            Authentication authentication
    ) {

        authorization.requirePlatformOwner(
                authentication,
                "platform.tenants.read"
        );

        return queries.summarizeTenants();
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public PlatformAuditPage findAuditEvents(
            Authentication authentication,
            PlatformAuditQuery query
    ) {

        authorization.requirePlatformOwner(
                authentication,
                "platform.audit.read"
        );

        if (query == null) {

            throw new IllegalArgumentException(
                    "Audit query is required."
            );
        }

        return queries.findAuditEvents(query);
    }
}
