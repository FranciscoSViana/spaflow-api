package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

public record ReceivableBalance(

        Money originalAmount,

        Money discountAmount,

        Money netAmount,

        FinancialTotal totalPaid,

        FinancialTotal totalRefunded,

        Money netPaid,

        Money outstandingAmount,

        ReceivableStatus status

) {

    public ReceivableBalance {

        if (originalAmount == null
                || discountAmount == null
                || netAmount == null
                || totalPaid == null
                || totalRefunded == null
                || netPaid == null
                || outstandingAmount == null
                || status == null) {

            throw new FinancialDomainException(
                    "Dados do saldo financeiro obrigatórios."
            );
        }

        if (!originalAmount.subtract(discountAmount)
                .isEqualTo(netAmount)) {

            throw new FinancialDomainException(
                    "Valor líquido contratado inconsistente."
            );
        }

        Money calculatedNetPaid = totalPaid
                .subtract(totalRefunded)
                .toMoney();

        if (!calculatedNetPaid.isEqualTo(netPaid)) {

            throw new FinancialDomainException(
                    "Valor líquido recebido inconsistente."
            );
        }

        if (!netAmount.subtract(netPaid)
                .isEqualTo(outstandingAmount)) {

            throw new FinancialDomainException(
                    "Saldo devedor inconsistente."
            );
        }

        if (status == ReceivableStatus.CANCELLED) {

            if (!netPaid.isZero()) {

                throw new FinancialDomainException(
                        "Recebível cancelado possui valor recebido."
                );
            }

        } else {

            ReceivableStatus expectedStatus =
                    outstandingAmount.isZero()
                            ? ReceivableStatus.PAID
                            : netPaid.isZero()
                            ? ReceivableStatus.OPEN
                            : ReceivableStatus.PARTIALLY_PAID;

            if (status != expectedStatus) {

                throw new FinancialDomainException(
                        "Status financeiro inconsistente."
                );
            }
        }
    }

    public ReceivableBalance(
            Money originalAmount,
            Money discountAmount,
            Money netAmount,
            Money totalPaid,
            Money totalRefunded,
            Money netPaid,
            Money outstandingAmount,
            ReceivableStatus status
    ) {

        this(
                originalAmount,
                discountAmount,
                netAmount,
                FinancialTotal.of(totalPaid),
                FinancialTotal.of(totalRefunded),
                netPaid,
                outstandingAmount,
                status
        );
    }

    public Money collectibleAmount() {

        return status == ReceivableStatus.CANCELLED
                ? Money.ZERO
                : outstandingAmount;
    }
}
