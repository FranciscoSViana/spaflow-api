package com.spaflow.tenant.application.port.out;

import java.util.UUID;

public interface TenantAccessAuditPort {

    void recordReconciliation(
            UUID actorUserId,
            UUID tenantId
    );
}
