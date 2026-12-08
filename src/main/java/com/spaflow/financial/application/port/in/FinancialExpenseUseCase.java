package com.spaflow.financial.application.port.in;

import com.spaflow.financial.application.port.in.FinancialUseCase.OperationResult;
import com.spaflow.financial.domain.model.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public interface FinancialExpenseUseCase {

    FinancialExpenseCategory createCategory(
            UUID tenantId,
            String name,
            String description
    );

    FinancialExpenseCategory updateCategory(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description
    );

    FinancialExpenseCategory changeCategoryStatus(
            UUID tenantId,
            UUID categoryId,
            boolean active
    );

    OperationResult<FinancialExpense> createExpense(
            CreateExpenseCommand command
    );

    OperationResult<FinancialExpenseHistory> approveExpense(
            ApproveExpenseCommand command
    );

    OperationResult<FinancialExpensePayment> registerPayment(
            ExpensePaymentCommand command
    );

    OperationResult<FinancialExpenseReversal> registerReversal(
            ExpenseReversalCommand command
    );

    OperationResult<FinancialExpenseHistory> cancelExpense(
            CancelExpenseCommand command
    );

    ExpenseDetails getExpense(
            UUID tenantId,
            UUID expenseId
    );

    record ExpenseDetails(
            FinancialExpense expense,
            ExpenseBalance balance
    ) {
    }

    record CreateExpenseCommand(
            UUID tenantId,
            UUID categoryId,
            UUID actorId,
            String description,
            String supplierName,
            String documentReference,
            String notes,
            Money amount,
            LocalDate competenceDate,
            LocalDate dueDate,
            String idempotencyKey
    ) {
    }

    record ApproveExpenseCommand(
            UUID tenantId,
            UUID expenseId,
            UUID actorId,
            String idempotencyKey
    ) {
    }

    record ExpensePaymentCommand(
            UUID tenantId,
            UUID expenseId,
            UUID actorId,
            Money amount,
            PaymentMethod method,
            String notes,
            Instant paidAt,
            String idempotencyKey
    ) {
    }

    record ExpenseReversalCommand(
            UUID tenantId,
            UUID paymentId,
            UUID actorId,
            Money amount,
            String reason,
            Instant reversedAt,
            String idempotencyKey
    ) {
    }

    record CancelExpenseCommand(
            UUID tenantId,
            UUID expenseId,
            UUID actorId,
            String reason,
            String idempotencyKey
    ) {
    }
}
