package com.spaflow.financial.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record CashFlowSummary(

        Instant fromInclusive,
        Instant toExclusive,

        FinancialTotal customerPayments,
        FinancialTotal customerRefunds,

        FinancialTotal expensePayments,
        FinancialTotal expenseReversals

) {

    public CashFlowSummary {

        Objects.requireNonNull(fromInclusive);
        Objects.requireNonNull(toExclusive);

        Objects.requireNonNull(customerPayments);
        Objects.requireNonNull(customerRefunds);
        Objects.requireNonNull(expensePayments);
        Objects.requireNonNull(expenseReversals);

        if (!fromInclusive.isBefore(toExclusive)) {
            throw new IllegalArgumentException(
                    "Invalid cash flow period"
            );
        }
    }

    public BigDecimal totalInflows() {

        return customerPayments.amount()
                .add(expenseReversals.amount());
    }

    public BigDecimal totalOutflows() {

        return customerRefunds.amount()
                .add(expensePayments.amount());
    }

    public BigDecimal netCashFlow() {

        return totalInflows()
                .subtract(totalOutflows());
    }

    public String currency() {
        return Money.CURRENCY;
    }
}
