package com.spaflow.dashboard.application.port.out;

import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

public interface DashboardTenantQueryPort {

    Optional<ZoneId> findTimezone(UUID tenantId);
}
