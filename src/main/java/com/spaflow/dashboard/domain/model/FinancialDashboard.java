package com.spaflow.dashboard.domain.model;

import com.spaflow.financial.domain.model.CashFlowSummary;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

public record FinancialDashboard(

        DashboardPeriod period,

        ZoneId timezone,

        Instant generatedAt,

        CashFlowSummary cashFlow

) {

    public FinancialDashboard {

        Objects.requireNonNull(period);
        Objects.requireNonNull(timezone);
        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(cashFlow);

        if (!cashFlow.fromInclusive()
                .equals(period.fromInclusive(timezone))) {

            throw new IllegalArgumentException(
                    "Invalid financial dashboard start"
            );
        }

        if (!cashFlow.toExclusive()
                .equals(period.toExclusive(timezone))) {

            throw new IllegalArgumentException(
                    "Invalid financial dashboard end"
            );
        }
    }

    public BigDecimal grossReceipts() {

        return cashFlow.customerPayments().amount();
    }

    public BigDecimal customerRefunds() {

        return cashFlow.customerRefunds().amount();
    }

    public BigDecimal netReceipts() {

        return grossReceipts()
                .subtract(customerRefunds());
    }

    public BigDecimal paidExpenses() {

        return cashFlow.expensePayments().amount();
    }

    public BigDecimal expenseReversals() {

        return cashFlow.expenseReversals().amount();
    }

    public BigDecimal netExpenses() {

        return paidExpenses()
                .subtract(expenseReversals());
    }

    public BigDecimal totalInflows() {

        return cashFlow.totalInflows();
    }

    public BigDecimal totalOutflows() {

        return cashFlow.totalOutflows();
    }

    public BigDecimal netCashFlow() {

        return cashFlow.netCashFlow();
    }

    public String currency() {

        return cashFlow.currency();
    }
}
