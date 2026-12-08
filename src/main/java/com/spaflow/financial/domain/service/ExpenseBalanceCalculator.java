package com.spaflow.financial.domain.service;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.ExpenseBalance;
import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.FinancialTotal;
import com.spaflow.financial.domain.model.Money;

public final class ExpenseBalanceCalculator {

    private ExpenseBalanceCalculator() {
    }

    public static ExpenseBalance calculate(

            Money originalAmount,
            FinancialTotal totalPaid,
            FinancialTotal totalReversed,
            ExpenseStatus currentStatus

    ) {

        if (originalAmount == null
                || totalPaid == null
                || totalReversed == null
                || currentStatus == null) {

            throw new FinancialDomainException(
                    "Dados obrigatórios para cálculo da despesa."
            );
        }

        if (!originalAmount.isPositive()) {

            throw new FinancialDomainException(
                    "Valor da despesa deve ser positivo."
            );
        }

        if (totalReversed.isGreaterThan(totalPaid)) {

            throw new FinancialDomainException(
                    "Total revertido superior ao total pago."
            );
        }

        FinancialTotal accumulatedNetPaid =
                totalPaid.subtract(totalReversed);

        if (accumulatedNetPaid.isGreaterThan(
                FinancialTotal.of(originalAmount)
        )) {

            throw new FinancialDomainException(
                    "Pagamento líquido superior ao valor da despesa."
            );
        }

        Money netPaid = accumulatedNetPaid.toMoney();

        Money outstandingAmount =
                originalAmount.subtract(netPaid);

        ExpenseStatus calculatedStatus =
                resolveStatus(
                        currentStatus,
                        totalPaid,
                        netPaid,
                        outstandingAmount
                );

        return new ExpenseBalance(
                originalAmount,
                totalPaid,
                totalReversed,
                netPaid,
                outstandingAmount,
                calculatedStatus
        );
    }

    private static ExpenseStatus resolveStatus(

            ExpenseStatus currentStatus,
            FinancialTotal totalPaid,
            Money netPaid,
            Money outstandingAmount

    ) {

        if (currentStatus == ExpenseStatus.CANCELLED) {

            if (!netPaid.isZero()) {

                throw new FinancialDomainException(
                        "Despesa cancelada possui pagamentos líquidos."
                );
            }

            return ExpenseStatus.CANCELLED;
        }

        if (currentStatus == ExpenseStatus.PENDING_APPROVAL) {

            if (!totalPaid.isZero()) {

                throw new FinancialDomainException(
                        "Despesa não aprovada possui pagamentos."
                );
            }

            return ExpenseStatus.PENDING_APPROVAL;
        }

        if (outstandingAmount.isZero()) {

            return ExpenseStatus.PAID;
        }

        if (netPaid.isZero()) {

            return ExpenseStatus.APPROVED;
        }

        return ExpenseStatus.PARTIALLY_PAID;
    }
}
