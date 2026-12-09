package com.spaflow.report.domain.model;

public enum FinancialMovementType {

    CUSTOMER_PAYMENT(true),

    CUSTOMER_REFUND(false),

    EXPENSE_PAYMENT(false),

    EXPENSE_REVERSAL(true);

    private final boolean inflow;

    FinancialMovementType(boolean inflow) {

        this.inflow = inflow;
    }

    public boolean isInflow() {

        return inflow;
    }
}
