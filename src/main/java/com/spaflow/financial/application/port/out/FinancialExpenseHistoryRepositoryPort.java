package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.ExpenseEventType;
import com.spaflow.financial.domain.model.FinancialExpenseHistory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialExpenseHistoryRepositoryPort {

    void insert(FinancialExpenseHistory history);

    Optional<FinancialExpenseHistory> findByOperation(
            UUID tenantId,
            ExpenseEventType eventType,
            String idempotencyKey
    );

    List<FinancialExpenseHistory> findByExpenseId(
            UUID tenantId,
            UUID expenseId,
            int limit,
            long offset
    );
}
