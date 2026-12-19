package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.domain.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;

public final class FinancialExpenseResponses {

    private FinancialExpenseResponses() {
    }

    public record CategoryResponse(
            UUID id,
            String name,
            String description,
            boolean active,
            Instant createdAt,
            Instant updatedAt,
            String recordNumber
    ) {

        public static CategoryResponse from(
                FinancialExpenseCategory category,
                BiFunction<TenantRecordType, UUID, String> numbers
        ) {

            return new CategoryResponse(
                    category.id(),
                    category.name(),
                    category.description(),
                    category.active(),
                    category.createdAt(),
                    category.updatedAt(),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, category.id())
            );
        }
    }

    public record ExpenseResponse(
            UUID id,
            UUID categoryId,
            String categoryName,
            String description,
            String supplierName,
            String documentReference,
            String notes,
            BigDecimal amount,
            String currency,
            LocalDate competenceDate,
            LocalDate dueDate,
            ExpenseStatus status,
            UUID createdBy,
            UUID approvedBy,
            Instant approvedAt,
            UUID cancelledBy,
            Instant cancelledAt,
            String cancellationReason,
            long version,
            Instant createdAt,
            Instant updatedAt,
            String recordNumber,
            String categoryRecordNumber,
            FinancialActorResponse createdByActor,
            FinancialActorResponse approvedByActor,
            FinancialActorResponse cancelledByActor
    ) {

        public static ExpenseResponse from(
                FinancialExpense expense,
                BiFunction<TenantRecordType, UUID, String> numbers,
                Function<UUID, FinancialActorResponse> actors
        ) {

            return new ExpenseResponse(
                    expense.id(),
                    expense.categoryId(),
                    expense.categoryNameSnapshot(),
                    expense.description(),
                    expense.supplierName(),
                    expense.documentReference(),
                    expense.notes(),
                    expense.amount().amount(),
                    Money.CURRENCY,
                    expense.competenceDate(),
                    expense.dueDate(),
                    expense.status(),
                    expense.createdBy(),
                    expense.approvedBy(),
                    expense.approvedAt(),
                    expense.cancelledBy(),
                    expense.cancelledAt(),
                    expense.cancellationReason(),
                    expense.version(),
                    expense.createdAt(),
                    expense.updatedAt(),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE, expense.id()),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, expense.categoryId()),
                    actors.apply(expense.createdBy()),
                    actors.apply(expense.approvedBy()),
                    actors.apply(expense.cancelledBy())
            );
        }
    }

    public record ExpenseDetailsResponse(
            ExpenseResponse expense,
            BigDecimal totalPaid,
            BigDecimal totalReversed,
            BigDecimal netPaid,
            BigDecimal outstandingAmount,
            BigDecimal payableAmount
    ) {

        public static ExpenseDetailsResponse from(
                FinancialExpenseUseCase.ExpenseDetails details,
                BiFunction<TenantRecordType, UUID, String> numbers,
                Function<UUID, FinancialActorResponse> actors
        ) {

            ExpenseBalance balance = details.balance();

            return new ExpenseDetailsResponse(
                    ExpenseResponse.from(details.expense(), numbers, actors),
                    balance.totalPaid().amount(),
                    balance.totalReversed().amount(),
                    balance.netPaid().amount(),
                    balance.outstandingAmount().amount(),
                    balance.payableAmount().amount()
            );
        }
    }

    public record ExpensePaymentResponse(
            UUID id,
            UUID expenseId,
            BigDecimal amount,
            String currency,
            PaymentMethod method,
            String notes,
            Instant paidAt,
            UUID createdBy,
            Instant createdAt,
            String recordNumber,
            String expenseRecordNumber,
            FinancialActorResponse createdByActor
    ) {

        public static ExpensePaymentResponse from(
                FinancialExpensePayment payment,
                BiFunction<TenantRecordType, UUID, String> numbers,
                Function<UUID, FinancialActorResponse> actors
        ) {

            return new ExpensePaymentResponse(
                    payment.id(),
                    payment.expenseId(),
                    payment.amount().amount(),
                    Money.CURRENCY,
                    payment.method(),
                    payment.notes(),
                    payment.paidAt(),
                    payment.createdBy(),
                    payment.createdAt(),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, payment.id()),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE, payment.expenseId()),
                    actors.apply(payment.createdBy())
            );
        }
    }

    public record ExpenseReversalResponse(
            UUID id,
            UUID paymentId,
            BigDecimal amount,
            String currency,
            String reason,
            Instant reversedAt,
            UUID createdBy,
            Instant createdAt,
            String recordNumber,
            String paymentRecordNumber,
            FinancialActorResponse createdByActor
    ) {

        public static ExpenseReversalResponse from(
                FinancialExpenseReversal reversal,
                BiFunction<TenantRecordType, UUID, String> numbers,
                Function<UUID, FinancialActorResponse> actors
        ) {

            return new ExpenseReversalResponse(
                    reversal.id(),
                    reversal.paymentId(),
                    reversal.amount().amount(),
                    Money.CURRENCY,
                    reversal.reason(),
                    reversal.reversedAt(),
                    reversal.createdBy(),
                    reversal.createdAt(),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, reversal.id()),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, reversal.paymentId()),
                    actors.apply(reversal.createdBy())
            );
        }
    }

    public record ExpenseHistoryResponse(
            UUID id,
            UUID expenseId,
            ExpenseEventType eventType,
            ExpenseStatus previousStatus,
            ExpenseStatus newStatus,
            UUID paymentId,
            UUID reversalId,
            String reason,
            long expenseVersion,
            UUID actorId,
            Instant createdAt,
            String expenseRecordNumber,
            String paymentRecordNumber,
            String reversalRecordNumber,
            FinancialActorResponse actor
    ) {

        public static ExpenseHistoryResponse from(
                FinancialExpenseHistory history,
                BiFunction<TenantRecordType, UUID, String> numbers,
                Function<UUID, FinancialActorResponse> actors
        ) {

            return new ExpenseHistoryResponse(
                    history.id(),
                    history.expenseId(),
                    history.eventType(),
                    history.previousStatus(),
                    history.newStatus(),
                    history.paymentId(),
                    history.reversalId(),
                    history.reason(),
                    history.expenseVersion(),
                    history.actorId(),
                    history.createdAt(),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE, history.expenseId()),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, history.paymentId()),
                    numbers.apply(TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, history.reversalId()),
                    actors.apply(history.actorId())
            );
        }
    }
}
