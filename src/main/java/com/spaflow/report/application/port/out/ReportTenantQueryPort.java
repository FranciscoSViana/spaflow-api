package com.spaflow.report.application.port.out;

import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

public interface ReportTenantQueryPort {

    Optional<ZoneId> findTimezone(UUID tenantId);
}
