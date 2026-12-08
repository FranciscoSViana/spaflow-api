package com.spaflow.financial.application.port.out;

import java.util.UUID;

public interface FinancialOperationLockPort {

    void acquire(
            UUID tenantId,
            String operation,
            String idempotencyKey
    );
}
