package com.spaflow.financial.application.exception;

import java.util.Objects;

public class FinancialExpenseApplicationException
        extends RuntimeException {

    public enum Code {

        EXPENSE_NOT_FOUND,
        CATEGORY_NOT_FOUND,
        CATEGORY_ALREADY_EXISTS,
        CATEGORY_INACTIVE,
        EXPENSE_PAYMENT_NOT_FOUND,
        CONCURRENT_MODIFICATION,
        INVALID_OPERATION,
        INCONSISTENT_BALANCE
    }

    private final Code code;

    public FinancialExpenseApplicationException(
            Code code,
            String message
    ) {
        super(message);
        this.code = Objects.requireNonNull(code);
    }

    public Code getCode() {
        return code;
    }
}
