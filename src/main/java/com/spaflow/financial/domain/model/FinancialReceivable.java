package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.service.ReceivableBalanceCalculator;

import java.time.Instant;
import java.util.UUID;

public record FinancialReceivable(

        UUID id,

        UUID tenantId,

        UUID appointmentId,

        Money originalAmount,

        Money discountAmount,

        ReceivableStatus status,

        long version,

        Instant createdAt,

        Instant updatedAt

) {

    public FinancialReceivable {

        if (id == null
                || tenantId == null
                || appointmentId == null
                || originalAmount == null
                || discountAmount == null
                || status == null
                || createdAt == null
                || updatedAt == null) {

            throw new FinancialDomainException(
                    "Dados obrigatórios do recebível inválidos."
            );
        }

        if (discountAmount.isGreaterThan(originalAmount)) {

            throw new FinancialDomainException(
                    "Desconto superior ao valor original."
            );
        }

        if (version < 0) {

            throw new FinancialDomainException(
                    "Versão do recebível inválida."
            );
        }

        if (updatedAt.isBefore(createdAt)) {

            throw new FinancialDomainException(
                    "Data de atualização inválida."
            );
        }
    }

    public static FinancialReceivable create(

            UUID tenantId,

            UUID appointmentId,

            Money originalAmount,

            Instant now

    ) {

        if (originalAmount == null) {

            throw new FinancialDomainException(
                    "Valor original obrigatório."
            );
        }

        ReceivableStatus initialStatus =
                originalAmount.isZero()
                        ? ReceivableStatus.PAID
                        : ReceivableStatus.OPEN;

        return new FinancialReceivable(
                UUID.randomUUID(),
                tenantId,
                appointmentId,
                originalAmount,
                Money.ZERO,
                initialStatus,
                0,
                now,
                now
        );
    }

    public ReceivableBalance calculateBalance(

            Money totalPaid,

            Money totalRefunded

    ) {

        return ReceivableBalanceCalculator.calculate(
                originalAmount,
                discountAmount,
                totalPaid,
                totalRefunded,
                status == ReceivableStatus.CANCELLED
        );
    }

    public FinancialReceivable applyDiscount(

            Money newDiscount,

            Money totalPaid,

            Money totalRefunded,

            Instant now

    ) {

        ensureNotCancelled();

        ReceivableBalance balance =
                ReceivableBalanceCalculator.calculate(
                        originalAmount,
                        newDiscount,
                        totalPaid,
                        totalRefunded,
                        false
                );

        return updated(
                newDiscount,
                balance.status(),
                now
        );
    }

    public FinancialReceivable reconcile(

            Money totalPaid,

            Money totalRefunded,

            Instant now

    ) {

        ensureNotCancelled();

        ReceivableBalance balance =
                calculateBalance(
                        totalPaid,
                        totalRefunded
                );

        return updated(
                discountAmount,
                balance.status(),
                now
        );
    }

    public FinancialReceivable cancel(

            Money totalPaid,

            Money totalRefunded,

            Instant now

    ) {

        ensureNotCancelled();

        ReceivableBalance balance =
                ReceivableBalanceCalculator.calculate(
                        originalAmount,
                        discountAmount,
                        totalPaid,
                        totalRefunded,
                        true
                );

        return updated(
                discountAmount,
                balance.status(),
                now
        );
    }

    public void validatePayment(

            Money amount,

            Money totalPaid,

            Money totalRefunded

    ) {

        ensureNotCancelled();

        if (amount == null || !amount.isPositive()) {

            throw new FinancialDomainException(
                    "Pagamento deve possuir valor positivo."
            );
        }

        ReceivableBalance balance =
                calculateBalance(
                        totalPaid,
                        totalRefunded
                );

        if (amount.isGreaterThan(
                balance.outstandingAmount()
        )) {

            throw new FinancialDomainException(
                    "Pagamento superior ao saldo devedor."
            );
        }
    }

    private FinancialReceivable updated(

            Money discount,

            ReceivableStatus newStatus,

            Instant now

    ) {

        if (now == null || now.isBefore(updatedAt)) {

            throw new FinancialDomainException(
                    "Data de atualização inválida."
            );
        }

        return new FinancialReceivable(
                id,
                tenantId,
                appointmentId,
                originalAmount,
                discount,
                newStatus,
                Math.incrementExact(version),
                createdAt,
                now
        );
    }

    private void ensureNotCancelled() {

        if (status == ReceivableStatus.CANCELLED) {

            throw new FinancialDomainException(
                    "Recebível cancelado não pode ser alterado."
            );
        }
    }
}
