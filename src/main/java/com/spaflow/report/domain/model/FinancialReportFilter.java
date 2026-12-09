package com.spaflow.report.domain.model;

import java.util.Objects;

public record FinancialReportFilter(
        ReportPeriod period,
        FinancialMovementType movementType,
        String paymentMethod
) {

    public FinancialReportFilter {

        Objects.requireNonNull(period);

        if (paymentMethod != null) {

            paymentMethod = paymentMethod.strip();

            if (!paymentMethod.matches("[A-Z][A-Z0-9_]{0,39}")) {

                throw new IllegalArgumentException(
                        "Forma de pagamento inválida."
                );
            }
        }
    }
}
