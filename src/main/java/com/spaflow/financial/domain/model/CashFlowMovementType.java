package com.spaflow.financial.domain.model;

public enum CashFlowMovementType {

    CUSTOMER_PAYMENT(true),

    CUSTOMER_REFUND(false),

    EXPENSE_PAYMENT(false),

    EXPENSE_REVERSAL(true);

    private final boolean inflow;

    CashFlowMovementType(boolean inflow) {

        this.inflow = inflow;
    }

    public boolean isInflow() {

        return inflow;
    }
}
