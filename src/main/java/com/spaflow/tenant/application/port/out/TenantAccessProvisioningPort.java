package com.spaflow.tenant.application.port.out;

import java.util.UUID;

public interface TenantAccessProvisioningPort {

    void provision(UUID tenantId);
}
