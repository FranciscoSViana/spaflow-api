package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.domain.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class FinancialExpenseResponses {

    private FinancialExpenseResponses() {
    }

    public record CategoryResponse(
            UUID id,
            String name,
            String description,
            boolean active,
            Instant createdAt,
            Instant updatedAt
    ) {

        public static CategoryResponse from(
                FinancialExpenseCategory category
        ) {

            return new CategoryResponse(
                    category.id(),
                    category.name(),
                    category.description(),
                    category.active(),
                    category.createdAt(),
                    category.updatedAt()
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
            Instant updatedAt
    ) {

        public static ExpenseResponse from(
                FinancialExpense expense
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
                    expense.updatedAt()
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
                FinancialExpenseUseCase.ExpenseDetails details
        ) {

            ExpenseBalance balance = details.balance();

            return new ExpenseDetailsResponse(
                    ExpenseResponse.from(details.expense()),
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
            Instant createdAt
    ) {

        public static ExpensePaymentResponse from(
                FinancialExpensePayment payment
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
                    payment.createdAt()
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
            Instant createdAt
    ) {

        public static ExpenseReversalResponse from(
                FinancialExpenseReversal reversal
        ) {

            return new ExpenseReversalResponse(
                    reversal.id(),
                    reversal.paymentId(),
                    reversal.amount().amount(),
                    Money.CURRENCY,
                    reversal.reason(),
                    reversal.reversedAt(),
                    reversal.createdBy(),
                    reversal.createdAt()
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
            Instant createdAt
    ) {

        public static ExpenseHistoryResponse from(
                FinancialExpenseHistory history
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
                    history.createdAt()
            );
        }
    }
}
