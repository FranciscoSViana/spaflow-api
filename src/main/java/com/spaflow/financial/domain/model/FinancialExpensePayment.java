package com.spaflow.financial.domain.model;

import java.time.Instant;
import java.util.UUID;

import static com.spaflow.financial.domain.policy.ExpenseOperationPolicy.*;

public record FinancialExpensePayment(

        UUID id,
        UUID tenantId,
        UUID expenseId,

        Money amount,
        PaymentMethod method,

        String idempotencyKey,
        String requestFingerprint,
        String notes,

        Instant paidAt,
        UUID createdBy,
        Instant createdAt

) {

    public FinancialExpensePayment {

        validateIdentity(id, tenantId);

        require(
                expenseId != null,
                "Despesa obrigatória."
        );

        require(
                method != null,
                "Forma de pagamento obrigatória."
        );

        notes = optionalText(
                notes,
                1000,
                "Observações"
        );

        validateMovement(
                amount,
                idempotencyKey,
                requestFingerprint,
                createdBy,
                paidAt,
                createdAt
        );
    }

    public static FinancialExpensePayment create(

            UUID tenantId,
            UUID expenseId,
            Money amount,
            PaymentMethod method,
            String idempotencyKey,
            String requestFingerprint,
            String notes,
            Instant paidAt,
            UUID actorId,
            Instant now

    ) {

        return new FinancialExpensePayment(
                UUID.randomUUID(),
                tenantId,
                expenseId,
                amount,
                method,
                idempotencyKey,
                requestFingerprint,
                notes,
                paidAt,
                actorId,
                now
        );
    }

    public Money reversibleAmount(
            FinancialTotal totalReversed
    ) {

        require(
                totalReversed != null,
                "Total revertido obrigatório."
        );

        require(
                !totalReversed.isGreaterThan(
                        FinancialTotal.of(amount)
                ),
                "Total revertido superior ao pagamento."
        );

        return FinancialTotal.of(amount)
                .subtract(totalReversed)
                .toMoney();
    }

    public void validateReversal(
            Money reversalAmount,
            FinancialTotal totalReversed
    ) {

        require(
                reversalAmount != null
                        && reversalAmount.isPositive(),
                "Reversão deve possuir valor positivo."
        );

        require(
                !reversalAmount.isGreaterThan(
                        reversibleAmount(totalReversed)
                ),
                "Reversão superior ao saldo do pagamento."
        );
    }
}
