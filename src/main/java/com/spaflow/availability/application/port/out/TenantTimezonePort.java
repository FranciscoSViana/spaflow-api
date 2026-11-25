package com.spaflow.availability.application.port.out;

import java.time.ZoneId;
import java.util.UUID;

public interface TenantTimezonePort {

    ZoneId timezone(UUID tenantId);
}
