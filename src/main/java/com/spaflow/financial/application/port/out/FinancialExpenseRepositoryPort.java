package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.FinancialExpense;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialExpenseRepositoryPort {

    void insert(FinancialExpense expense);

    Optional<FinancialExpense> findById(
            UUID tenantId,
            UUID expenseId
    );

    Optional<FinancialExpense> findByIdForUpdate(
            UUID tenantId,
            UUID expenseId
    );

    Optional<FinancialExpense> findByIdempotencyKey(
            UUID tenantId,
            String idempotencyKey
    );

    List<FinancialExpense> findAll(
            UUID tenantId,
            UUID categoryId,
            ExpenseStatus status,
            LocalDate dueFrom,
            LocalDate dueTo,
            int limit,
            long offset
    );

    boolean update(
            FinancialExpense expense,
            long expectedVersion
    );
}
