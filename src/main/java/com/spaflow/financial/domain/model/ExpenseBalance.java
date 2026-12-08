package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

public record ExpenseBalance(

        Money originalAmount,
        FinancialTotal totalPaid,
        FinancialTotal totalReversed,
        Money netPaid,
        Money outstandingAmount,
        ExpenseStatus status

) {

    public ExpenseBalance {

        if (originalAmount == null
                || totalPaid == null
                || totalReversed == null
                || netPaid == null
                || outstandingAmount == null
                || status == null) {

            throw new FinancialDomainException(
                    "Saldo da despesa possui dados obrigatórios ausentes."
            );
        }

        if (!originalAmount.isPositive()) {

            throw new FinancialDomainException(
                    "Valor original da despesa deve ser positivo."
            );
        }

        if (totalReversed.isGreaterThan(totalPaid)) {

            throw new FinancialDomainException(
                    "Total revertido superior ao total pago."
            );
        }

        FinancialTotal calculatedNetPaid =
                totalPaid.subtract(totalReversed);

        if (calculatedNetPaid.isGreaterThan(
                FinancialTotal.of(originalAmount)
        )) {

            throw new FinancialDomainException(
                    "Pagamento líquido superior ao valor da despesa."
            );
        }

        if (!calculatedNetPaid.toMoney().isEqualTo(netPaid)) {

            throw new FinancialDomainException(
                    "Pagamento líquido inconsistente."
            );
        }

        Money calculatedOutstanding =
                originalAmount.subtract(netPaid);

        if (!calculatedOutstanding.isEqualTo(
                outstandingAmount
        )) {

            throw new FinancialDomainException(
                    "Saldo pendente da despesa inconsistente."
            );
        }

        switch (status) {

            case PENDING_APPROVAL, CANCELLED, APPROVED -> {

                if (!netPaid.isZero()) {

                    throw new FinancialDomainException(
                            "Status incompatível com pagamentos líquidos."
                    );
                }
            }

            case PARTIALLY_PAID -> {

                if (netPaid.isZero()
                        || outstandingAmount.isZero()) {

                    throw new FinancialDomainException(
                            "Saldo incompatível com pagamento parcial."
                    );
                }
            }

            case PAID -> {

                if (!outstandingAmount.isZero()) {

                    throw new FinancialDomainException(
                            "Despesa quitada possui saldo pendente."
                    );
                }
            }
        }

        if (status == ExpenseStatus.PENDING_APPROVAL
                && !totalPaid.isZero()) {

            throw new FinancialDomainException(
                    "Despesa não aprovada possui pagamentos."
            );
        }
    }

    public Money payableAmount() {

        return switch (status) {

            case APPROVED, PARTIALLY_PAID -> outstandingAmount;

            case PENDING_APPROVAL, PAID, CANCELLED -> Money.ZERO;
        };
    }
}
