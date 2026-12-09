package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record ReceivablesDashboard(

        Instant generatedAt,

        long openCount,

        long partiallyPaidCount,

        long paidCount,

        long cancelledCount,

        BigDecimal originalAmount,

        BigDecimal discountAmount,

        BigDecimal grossPaidAmount,

        BigDecimal refundedAmount

) {

    public ReceivablesDashboard {

        Objects.requireNonNull(generatedAt);
        Objects.requireNonNull(originalAmount);
        Objects.requireNonNull(discountAmount);
        Objects.requireNonNull(grossPaidAmount);
        Objects.requireNonNull(refundedAmount);

        if (openCount < 0
                || partiallyPaidCount < 0
                || paidCount < 0
                || cancelledCount < 0) {

            throw new IllegalArgumentException(
                    "Invalid receivable counts"
            );
        }

        if (originalAmount.signum() < 0
                || discountAmount.signum() < 0
                || grossPaidAmount.signum() < 0
                || refundedAmount.signum() < 0) {

            throw new IllegalArgumentException(
                    "Invalid receivable amounts"
            );
        }

        if (discountAmount.compareTo(originalAmount) > 0) {

            throw new IllegalArgumentException(
                    "Invalid receivable discount"
            );
        }

        if (refundedAmount.compareTo(grossPaidAmount) > 0) {

            throw new IllegalArgumentException(
                    "Invalid refunded amount"
            );
        }

        BigDecimal netAmount =
                originalAmount.subtract(discountAmount);

        BigDecimal netPaid =
                grossPaidAmount.subtract(refundedAmount);

        if (netPaid.compareTo(netAmount) > 0) {

            throw new IllegalArgumentException(
                    "Invalid receivable balance"
            );
        }
    }

    public long totalCount() {

        return openCount
                + partiallyPaidCount
                + paidCount
                + cancelledCount;
    }

    public long outstandingCount() {

        return openCount + partiallyPaidCount;
    }

    public BigDecimal netContractedAmount() {

        return originalAmount.subtract(discountAmount);
    }

    public BigDecimal netPaidAmount() {

        return grossPaidAmount.subtract(refundedAmount);
    }

    public BigDecimal outstandingAmount() {

        return netContractedAmount()
                .subtract(netPaidAmount());
    }
}
