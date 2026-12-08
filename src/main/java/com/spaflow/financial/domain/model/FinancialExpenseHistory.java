package com.spaflow.financial.domain.model;

import java.time.Instant;
import java.util.UUID;

import static com.spaflow.financial.domain.policy.ExpenseOperationPolicy.*;

public record FinancialExpenseHistory(

        UUID id,
        UUID tenantId,
        UUID expenseId,

        ExpenseEventType eventType,
        ExpenseStatus previousStatus,
        ExpenseStatus newStatus,

        UUID paymentId,
        UUID reversalId,

        String reason,
        String idempotencyKey,
        String requestFingerprint,

        long expenseVersion,

        UUID actorId,
        Instant createdAt

) {

    public FinancialExpenseHistory {

        validateIdentity(id, tenantId);

        require(
                expenseId != null
                        && eventType != null
                        && newStatus != null
                        && actorId != null
                        && createdAt != null,
                "Dados obrigatórios do histórico ausentes."
        );

        require(
                expenseVersion >= 0,
                "Versão do histórico inválida."
        );

        validateIdempotency(
                idempotencyKey,
                requestFingerprint
        );

        reason = optionalText(
                reason,
                500,
                "Motivo"
        );

        boolean validTransition = switch (eventType) {

            case CREATED -> previousStatus == null
                    && newStatus == ExpenseStatus.PENDING_APPROVAL
                    && expenseVersion == 0;

            case APPROVED -> previousStatus == ExpenseStatus.PENDING_APPROVAL
                    && newStatus == ExpenseStatus.APPROVED
                    && expenseVersion > 0;

            case PAYMENT_REGISTERED -> (
                    previousStatus == ExpenseStatus.APPROVED
                            || previousStatus == ExpenseStatus.PARTIALLY_PAID
            )
                    && (
                    newStatus == ExpenseStatus.PARTIALLY_PAID
                            || newStatus == ExpenseStatus.PAID
            )
                    && expenseVersion > 0;

            case PAYMENT_REVERSED -> (
                    previousStatus == ExpenseStatus.PAID
                            || previousStatus == ExpenseStatus.PARTIALLY_PAID
            )
                    && (
                    newStatus == ExpenseStatus.APPROVED
                            || newStatus == ExpenseStatus.PARTIALLY_PAID
            )
                    && expenseVersion > 0;

            case CANCELLED -> (
                    previousStatus == ExpenseStatus.PENDING_APPROVAL
                            || previousStatus == ExpenseStatus.APPROVED
            )
                    && newStatus == ExpenseStatus.CANCELLED
                    && expenseVersion > 0;
        };

        require(
                validTransition,
                "Transição de histórico inválida."
        );

        switch (eventType) {

            case PAYMENT_REGISTERED -> require(
                    paymentId != null && reversalId == null,
                    "Referência de pagamento inválida."
            );

            case PAYMENT_REVERSED -> {

                require(
                        paymentId != null && reversalId != null,
                        "Referências de reversão obrigatórias."
                );

                require(
                        reason != null,
                        "Motivo da reversão obrigatório."
                );
            }

            case CANCELLED -> {

                require(
                        paymentId == null && reversalId == null,
                        "Cancelamento não deve referenciar movimentações."
                );

                require(
                        reason != null,
                        "Motivo do cancelamento obrigatório."
                );
            }

            case CREATED, APPROVED -> require(
                    paymentId == null && reversalId == null,
                    "Referências financeiras inesperadas."
            );
        }
    }

    public static FinancialExpenseHistory create(

            FinancialExpense previous,
            FinancialExpense current,
            ExpenseEventType eventType,
            UUID paymentId,
            UUID reversalId,
            String reason,
            String idempotencyKey,
            String requestFingerprint,
            UUID actorId,
            Instant now

    ) {

        require(
                current != null,
                "Despesa atual obrigatória."
        );

        if (previous != null) {

            require(
                    previous.id().equals(current.id())
                            && previous.tenantId().equals(
                            current.tenantId()
                    ),
                    "Histórico referencia despesas diferentes."
            );

            require(
                    current.version()
                            == Math.incrementExact(previous.version()),
                    "Versão do histórico inconsistente."
            );

        } else {

            require(
                    eventType == ExpenseEventType.CREATED,
                    "Histórico anterior obrigatório."
            );
        }

        require(
                now != null
                        && !now.isBefore(current.updatedAt()),
                "Data do histórico inválida."
        );

        return new FinancialExpenseHistory(
                UUID.randomUUID(),
                current.tenantId(),
                current.id(),
                eventType,
                previous == null ? null : previous.status(),
                current.status(),
                paymentId,
                reversalId,
                reason,
                idempotencyKey,
                requestFingerprint,
                current.version(),
                actorId,
                now
        );
    }
}
