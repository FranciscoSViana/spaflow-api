package com.spaflow.financial.application.exception;

import java.util.Objects;

public class FinancialApplicationException
        extends RuntimeException {

    public enum Code {

        RECEIVABLE_NOT_FOUND,

        BOOKING_NOT_FOUND,

        PAYMENT_NOT_FOUND,

        BOOKING_NOT_ELIGIBLE,

        IDEMPOTENCY_CONFLICT,

        CONCURRENT_MODIFICATION,

        INVALID_OPERATION,

        INCONSISTENT_BALANCE
    }

    private final Code code;

    public FinancialApplicationException(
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
