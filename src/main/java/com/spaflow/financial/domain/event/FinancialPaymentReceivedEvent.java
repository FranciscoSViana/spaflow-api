package com.spaflow.financial.domain.event;

import java.util.Objects;
import java.util.UUID;

public record FinancialPaymentReceivedEvent(
        UUID tenantId,
        UUID paymentId
) {

    public FinancialPaymentReceivedEvent {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(paymentId);
    }
}
