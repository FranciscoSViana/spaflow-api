package com.spaflow.financial.domain.service;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.FinancialTotal;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.ReceivableBalance;
import com.spaflow.financial.domain.model.ReceivableStatus;

public final class ReceivableBalanceCalculator {

    private ReceivableBalanceCalculator() {
    }

    public static ReceivableBalance calculate(
            Money originalAmount,
            Money discountAmount,
            Money totalPaid,
            Money totalRefunded,
            boolean cancelled
    ) {

        return calculate(
                originalAmount,
                discountAmount,
                FinancialTotal.of(totalPaid),
                FinancialTotal.of(totalRefunded),
                cancelled
        );
    }

    public static ReceivableBalance calculate(
            Money originalAmount,
            Money discountAmount,
            FinancialTotal totalPaid,
            FinancialTotal totalRefunded,
            boolean cancelled
    ) {

        if (originalAmount == null
                || discountAmount == null
                || totalPaid == null
                || totalRefunded == null) {

            throw new FinancialDomainException(
                    "Valores financeiros obrigatórios."
            );
        }

        if (discountAmount.isGreaterThan(originalAmount)) {

            throw new FinancialDomainException(
                    "Desconto superior ao valor original."
            );
        }

        if (totalRefunded.isGreaterThan(totalPaid)) {

            throw new FinancialDomainException(
                    "Estornos superiores aos pagamentos."
            );
        }

        Money netAmount =
                originalAmount.subtract(discountAmount);

        FinancialTotal accumulatedNetPaid =
                totalPaid.subtract(totalRefunded);

        if (accumulatedNetPaid.amount()
                .compareTo(netAmount.amount()) > 0) {

            throw new FinancialDomainException(
                    "Valor recebido superior ao valor contratado."
            );
        }

        Money netPaid = accumulatedNetPaid.toMoney();

        Money outstandingAmount =
                netAmount.subtract(netPaid);

        ReceivableStatus status;

        if (cancelled) {

            if (!netPaid.isZero()) {

                throw new FinancialDomainException(
                        "Não é possível cancelar um recebível com saldo recebido."
                );
            }

            status = ReceivableStatus.CANCELLED;

        } else if (outstandingAmount.isZero()) {

            status = ReceivableStatus.PAID;

        } else if (netPaid.isZero()) {

            status = ReceivableStatus.OPEN;

        } else {

            status = ReceivableStatus.PARTIALLY_PAID;
        }

        return new ReceivableBalance(
                originalAmount,
                discountAmount,
                netAmount,
                totalPaid,
                totalRefunded,
                netPaid,
                outstandingAmount,
                status
        );
    }
}
