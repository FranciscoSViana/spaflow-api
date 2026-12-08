package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CashFlowMovement(

        UUID id,

        UUID tenantId,

        CashFlowMovementType type,

        UUID referenceId,

        Money amount,

        Instant occurredAt

) {

    public CashFlowMovement {

        Objects.requireNonNull(id, "id");

        Objects.requireNonNull(tenantId, "tenantId");

        Objects.requireNonNull(type, "type");

        Objects.requireNonNull(referenceId, "referenceId");

        Objects.requireNonNull(amount, "amount");

        Objects.requireNonNull(occurredAt, "occurredAt");

        if (!amount.isPositive()) {

            throw new FinancialDomainException(
                    "Cash flow movement amount must be positive"
            );
        }
    }

    public boolean isInflow() {

        return type.isInflow();
    }

    public BigDecimal signedAmount() {

        return isInflow()
                ? amount.amount()
                : amount.amount().negate();
    }
}
