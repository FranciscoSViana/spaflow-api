package com.spaflow.financial.application.port.in;

import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.domain.model.*;

import java.time.LocalDate;
import java.util.UUID;

public interface FinancialExpenseQueryUseCase {

    FinancialExpenseCategory getCategory(
            UUID tenantId,
            UUID categoryId
    );

    FinancialPage<FinancialExpenseCategory> findCategories(
            UUID tenantId,
            Boolean active,
            int page,
            int size
    );

    FinancialPage<FinancialExpense> findExpenses(
            UUID tenantId,
            UUID categoryId,
            ExpenseStatus status,
            LocalDate dueFrom,
            LocalDate dueTo,
            int page,
            int size
    );

    FinancialPage<FinancialExpensePayment> findPayments(
            UUID tenantId,
            UUID expenseId,
            int page,
            int size
    );

    FinancialPage<FinancialExpenseReversal> findReversals(
            UUID tenantId,
            UUID paymentId,
            int page,
            int size
    );

    FinancialPage<FinancialExpenseHistory> findHistory(
            UUID tenantId,
            UUID expenseId,
            int page,
            int size
    );
}
