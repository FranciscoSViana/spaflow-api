package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.service.ExpenseBalanceCalculator;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static com.spaflow.financial.domain.policy.ExpenseOperationPolicy.*;

public record FinancialExpense(

        UUID id,
        UUID tenantId,
        UUID categoryId,

        String categoryNameSnapshot,
        String description,
        String supplierName,
        String documentReference,
        String notes,

        Money amount,

        LocalDate competenceDate,
        LocalDate dueDate,

        ExpenseStatus status,

        String idempotencyKey,
        String requestFingerprint,

        UUID createdBy,
        UUID approvedBy,
        Instant approvedAt,

        UUID cancelledBy,
        Instant cancelledAt,
        String cancellationReason,

        long version,
        Instant createdAt,
        Instant updatedAt

) {

    public FinancialExpense {

        validateIdentity(id, tenantId);

        require(
                categoryId != null,
                "Categoria obrigatória."
        );

        categoryNameSnapshot = requiredText(
                categoryNameSnapshot,
                120,
                "Nome da categoria"
        );

        description = requiredText(
                description,
                500,
                "Descrição da despesa"
        );

        supplierName = optionalText(
                supplierName,
                200,
                "Fornecedor"
        );

        documentReference = optionalText(
                documentReference,
                120,
                "Referência do documento"
        );

        notes = optionalText(
                notes,
                1000,
                "Observações"
        );

        require(
                amount != null && amount.isPositive(),
                "Valor da despesa deve ser positivo."
        );

        require(
                competenceDate != null && dueDate != null,
                "Datas financeiras obrigatórias."
        );

        require(
                status != null,
                "Status da despesa obrigatório."
        );

        validateIdempotency(
                idempotencyKey,
                requestFingerprint
        );

        require(
                createdBy != null,
                "Responsável pelo cadastro obrigatório."
        );

        require(
                version >= 0,
                "Versão inválida."
        );

        validateDates(createdAt, updatedAt);

        require(
                (approvedBy == null) == (approvedAt == null),
                "Dados de aprovação inconsistentes."
        );

        if (approvedAt != null) {

            require(
                    !approvedAt.isBefore(createdAt)
                            && !approvedAt.isAfter(updatedAt),
                    "Data de aprovação inválida."
            );
        }

        if (status == ExpenseStatus.PENDING_APPROVAL) {

            require(
                    approvedAt == null,
                    "Despesa pendente não pode estar aprovada."
            );
        }

        if (status == ExpenseStatus.APPROVED
                || status == ExpenseStatus.PARTIALLY_PAID
                || status == ExpenseStatus.PAID) {

            require(
                    approvedAt != null,
                    "Despesa deve possuir aprovação."
            );
        }

        if (status == ExpenseStatus.CANCELLED) {

            require(
                    cancelledBy != null
                            && cancelledAt != null,
                    "Dados de cancelamento obrigatórios."
            );

            cancellationReason = requiredText(
                    cancellationReason,
                    500,
                    "Motivo do cancelamento"
            );

            require(
                    !cancelledAt.isBefore(createdAt)
                            && !cancelledAt.isAfter(updatedAt),
                    "Data de cancelamento inválida."
            );

            require(
                    approvedAt == null
                            || !cancelledAt.isBefore(approvedAt),
                    "Cancelamento anterior à aprovação."
            );

        } else {

            require(
                    cancelledBy == null
                            && cancelledAt == null
                            && cancellationReason == null,
                    "Despesa ativa possui dados de cancelamento."
            );
        }
    }

    public static FinancialExpense create(

            UUID tenantId,
            FinancialExpenseCategory category,
            String description,
            String supplierName,
            String documentReference,
            String notes,
            Money amount,
            LocalDate competenceDate,
            LocalDate dueDate,
            String idempotencyKey,
            String requestFingerprint,
            UUID actorId,
            Instant now

    ) {

        require(
                category != null,
                "Categoria obrigatória."
        );

        require(
                category.tenantId().equals(tenantId),
                "Categoria pertence a outro tenant."
        );

        require(
                category.active(),
                "Categoria de despesa inativa."
        );

        return new FinancialExpense(
                UUID.randomUUID(),
                tenantId,
                category.id(),
                category.name(),
                description,
                supplierName,
                documentReference,
                notes,
                amount,
                competenceDate,
                dueDate,
                ExpenseStatus.PENDING_APPROVAL,
                idempotencyKey,
                requestFingerprint,
                actorId,
                null,
                null,
                null,
                null,
                null,
                0,
                now,
                now
        );
    }

    public ExpenseBalance calculateBalance(
            FinancialTotal totalPaid,
            FinancialTotal totalReversed
    ) {

        ExpenseBalance balance =
                ExpenseBalanceCalculator.calculate(
                        amount,
                        totalPaid,
                        totalReversed,
                        status
                );

        require(
                balance.status() == status,
                "Status persistido incompatível com o saldo."
        );

        return balance;
    }

    public FinancialExpense approve(
            UUID actorId,
            Instant now
    ) {

        require(
                status == ExpenseStatus.PENDING_APPROVAL,
                "Somente despesas pendentes podem ser aprovadas."
        );

        require(
                actorId != null,
                "Responsável pela aprovação obrigatório."
        );

        return transition(
                ExpenseStatus.APPROVED,
                actorId,
                now,
                null,
                null,
                null,
                now
        );
    }

    public void validatePayment(
            Money paymentAmount,
            FinancialTotal totalPaid,
            FinancialTotal totalReversed
    ) {

        require(
                status == ExpenseStatus.APPROVED
                        || status == ExpenseStatus.PARTIALLY_PAID,
                "Despesa não está disponível para pagamento."
        );

        require(
                paymentAmount != null
                        && paymentAmount.isPositive(),
                "Pagamento deve possuir valor positivo."
        );

        ExpenseBalance balance = calculateBalance(
                totalPaid,
                totalReversed
        );

        require(
                !paymentAmount.isGreaterThan(
                        balance.payableAmount()
                ),
                "Pagamento superior ao saldo disponível."
        );
    }

    public FinancialExpense registerPayment(
            Money paymentAmount,
            FinancialTotal totalPaid,
            FinancialTotal totalReversed,
            Instant now
    ) {

        validatePayment(
                paymentAmount,
                totalPaid,
                totalReversed
        );

        ExpenseBalance newBalance =
                ExpenseBalanceCalculator.calculate(
                        amount,
                        totalPaid.add(paymentAmount),
                        totalReversed,
                        status
                );

        return transition(
                newBalance.status(),
                approvedBy,
                approvedAt,
                null,
                null,
                null,
                now
        );
    }

    public FinancialExpense registerReversal(
            Money reversalAmount,
            FinancialTotal totalPaid,
            FinancialTotal totalReversed,
            Instant now
    ) {

        require(
                status == ExpenseStatus.PAID
                        || status == ExpenseStatus.PARTIALLY_PAID,
                "Despesa não possui status válido para reversão."
        );

        require(
                reversalAmount != null
                        && reversalAmount.isPositive(),
                "Valor da reversão deve ser positivo."
        );

        ExpenseBalance balance = calculateBalance(
                totalPaid,
                totalReversed
        );

        require(
                !reversalAmount.isGreaterThan(
                        balance.netPaid()
                ),
                "Reversão superior ao pagamento líquido."
        );

        ExpenseBalance newBalance =
                ExpenseBalanceCalculator.calculate(
                        amount,
                        totalPaid,
                        totalReversed.add(reversalAmount),
                        status
                );

        return transition(
                newBalance.status(),
                approvedBy,
                approvedAt,
                null,
                null,
                null,
                now
        );
    }

    public FinancialExpense cancel(
            UUID actorId,
            String reason,
            FinancialTotal totalPaid,
            FinancialTotal totalReversed,
            Instant now
    ) {

        require(
                status == ExpenseStatus.PENDING_APPROVAL
                        || status == ExpenseStatus.APPROVED,
                "Despesa não pode ser cancelada neste status."
        );

        require(
                actorId != null,
                "Responsável pelo cancelamento obrigatório."
        );

        ExpenseBalance balance = calculateBalance(
                totalPaid,
                totalReversed
        );

        require(
                balance.netPaid().isZero(),
                "Despesa possui pagamentos líquidos."
        );

        return transition(
                ExpenseStatus.CANCELLED,
                approvedBy,
                approvedAt,
                actorId,
                now,
                reason,
                now
        );
    }

    private FinancialExpense transition(

            ExpenseStatus newStatus,
            UUID newApprovedBy,
            Instant newApprovedAt,
            UUID newCancelledBy,
            Instant newCancelledAt,
            String newCancellationReason,
            Instant now

    ) {

        validateDates(updatedAt, now);

        return new FinancialExpense(
                id,
                tenantId,
                categoryId,
                categoryNameSnapshot,
                description,
                supplierName,
                documentReference,
                notes,
                amount,
                competenceDate,
                dueDate,
                newStatus,
                idempotencyKey,
                requestFingerprint,
                createdBy,
                newApprovedBy,
                newApprovedAt,
                newCancelledBy,
                newCancelledAt,
                newCancellationReason,
                Math.incrementExact(version),
                createdAt,
                now
        );
    }
}
