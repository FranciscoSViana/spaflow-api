package com.spaflow.report.domain.model;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record FinancialReportItem(
        UUID movementId,
        FinancialMovementType movementType,
        UUID referenceId,
        UUID originalPaymentId,
        Instant occurredAt,
        String paymentMethod,
        BigDecimal amount,
        BigDecimal signedAmount,
        String currency
) {

    public FinancialReportItem {

        Objects.requireNonNull(movementId);
        Objects.requireNonNull(movementType);
        Objects.requireNonNull(referenceId);
        Objects.requireNonNull(occurredAt);
        Objects.requireNonNull(amount);
        Objects.requireNonNull(signedAmount);
        Objects.requireNonNull(currency);

        if (amount.signum() <= 0) {

            throw new IllegalArgumentException(
                    "Valor da movimentação inválido."
            );
        }

        BigDecimal expected = movementType.isInflow()
                ? amount
                : amount.negate();

        if (expected.compareTo(signedAmount) != 0) {

            throw new IllegalArgumentException(
                    "Sinal da movimentação inválido."
            );
        }
    }

    public static FinancialReportItem of(
            UUID movementId,
            FinancialMovementType movementType,
            UUID referenceId,
            UUID originalPaymentId,
            Instant occurredAt,
            String paymentMethod,
            BigDecimal amount
    ) {

        return new FinancialReportItem(
                movementId,
                movementType,
                referenceId,
                originalPaymentId,
                occurredAt,
                paymentMethod,
                amount,
                movementType.isInflow()
                        ? amount
                        : amount.negate(),
                "BRL"
        );
    }
}
