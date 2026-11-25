package com.spaflow.tenant.application.port.in;

import java.util.UUID;

public interface ReconcileTenantAccessUseCase {

    void execute(UUID tenantId);
}
