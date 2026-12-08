package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialExpenseApplicationException;
import com.spaflow.financial.application.exception.FinancialExpenseApplicationException.Code;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.FinancialExpenseQueryUseCase;
import com.spaflow.financial.application.port.out.*;
import com.spaflow.financial.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class FinancialExpenseQueryService
        implements FinancialExpenseQueryUseCase {

    private static final int MAX_PAGE_SIZE = 100;

    private static final long MAX_OFFSET = 100_000L;

    private final FinancialExpenseCategoryRepositoryPort categories;

    private final FinancialExpenseRepositoryPort expenses;

    private final FinancialExpensePaymentRepositoryPort payments;

    private final FinancialExpenseReversalRepositoryPort reversals;

    private final FinancialExpenseHistoryRepositoryPort history;

    public FinancialExpenseQueryService(
            FinancialExpenseCategoryRepositoryPort categories,
            FinancialExpenseRepositoryPort expenses,
            FinancialExpensePaymentRepositoryPort payments,
            FinancialExpenseReversalRepositoryPort reversals,
            FinancialExpenseHistoryRepositoryPort history
    ) {

        this.categories = categories;
        this.expenses = expenses;
        this.payments = payments;
        this.reversals = reversals;
        this.history = history;
    }

    @Override
    public FinancialExpenseCategory getCategory(
            UUID tenantId,
            UUID categoryId
    ) {

        requireTenant(tenantId);
        requireId(categoryId, "Category");

        return categories.findById(
                tenantId,
                categoryId
        ).orElseThrow(() ->
                new FinancialExpenseApplicationException(
                        Code.CATEGORY_NOT_FOUND,
                        "Expense category not found"
                )
        );
    }

    @Override
    public FinancialPage<FinancialExpenseCategory> findCategories(
            UUID tenantId,
            Boolean active,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePagination(
                page,
                size
        );

        return FinancialPage.from(
                categories.findAll(
                        tenantId,
                        active,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialExpense> findExpenses(
            UUID tenantId,
            UUID categoryId,
            ExpenseStatus status,
            LocalDate dueFrom,
            LocalDate dueTo,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePagination(
                page,
                size
        );

        validateDateRange(
                dueFrom,
                dueTo
        );

        if (categoryId != null) {

            getCategory(
                    tenantId,
                    categoryId
            );
        }

        return FinancialPage.from(
                expenses.findAll(
                        tenantId,
                        categoryId,
                        status,
                        dueFrom,
                        dueTo,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialExpensePayment> findPayments(
            UUID tenantId,
            UUID expenseId,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePagination(
                page,
                size
        );

        requireExpense(
                tenantId,
                expenseId
        );

        return FinancialPage.from(
                payments.findByExpenseId(
                        tenantId,
                        expenseId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialExpenseReversal> findReversals(
            UUID tenantId,
            UUID paymentId,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePagination(
                page,
                size
        );

        requirePayment(
                tenantId,
                paymentId
        );

        return FinancialPage.from(
                reversals.findByPaymentId(
                        tenantId,
                        paymentId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialExpenseHistory> findHistory(
            UUID tenantId,
            UUID expenseId,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePagination(
                page,
                size
        );

        requireExpense(
                tenantId,
                expenseId
        );

        return FinancialPage.from(
                history.findByExpenseId(
                        tenantId,
                        expenseId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    private void requireExpense(
            UUID tenantId,
            UUID expenseId
    ) {

        requireId(expenseId, "Expense");

        expenses.findById(
                tenantId,
                expenseId
        ).orElseThrow(() ->
                new FinancialExpenseApplicationException(
                        Code.EXPENSE_NOT_FOUND,
                        "Expense not found"
                )
        );
    }

    private void requirePayment(
            UUID tenantId,
            UUID paymentId
    ) {

        requireId(paymentId, "Payment");

        payments.findById(
                tenantId,
                paymentId
        ).orElseThrow(() ->
                new FinancialExpenseApplicationException(
                        Code.EXPENSE_PAYMENT_NOT_FOUND,
                        "Expense payment not found"
                )
        );
    }

    private static long validatePagination(
            int page,
            int size
    ) {

        if (page < 0) {

            throw invalid(
                    "Page cannot be negative"
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw invalid(
                    "Page size must be between 1 and 100"
            );
        }

        long offset = (long) page * size;

        if (offset > MAX_OFFSET) {

            throw invalid(
                    "Pagination offset exceeds allowed limit"
            );
        }

        return offset;
    }

    private static void validateDateRange(
            LocalDate dueFrom,
            LocalDate dueTo
    ) {

        if (dueFrom != null
                && dueTo != null
                && dueFrom.isAfter(dueTo)) {

            throw invalid(
                    "Invalid expense due date range"
            );
        }
    }

    private static void requireTenant(
            UUID tenantId
    ) {

        requireId(
                tenantId,
                "Tenant"
        );
    }

    private static void requireId(
            UUID id,
            String resource
    ) {

        if (id == null) {

            throw invalid(
                    resource + " identifier is required"
            );
        }
    }

    private static FinancialExpenseApplicationException invalid(
            String message
    ) {

        return new FinancialExpenseApplicationException(
                Code.INVALID_OPERATION,
                message
        );
    }
}
