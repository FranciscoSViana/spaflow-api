package com.spaflow.financial.domain.event;

import java.util.Objects;
import java.util.UUID;

public record FinancialPaymentRefundedEvent(
        UUID tenantId,
        UUID refundId
) {

    public FinancialPaymentRefundedEvent {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(refundId);
    }
}
