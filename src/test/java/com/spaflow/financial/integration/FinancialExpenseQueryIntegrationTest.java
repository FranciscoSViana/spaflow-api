package com.spaflow.financial.integration;

import com.spaflow.financial.application.exception.FinancialExpenseApplicationException;
import com.spaflow.financial.application.exception.FinancialExpenseApplicationException.Code;
import com.spaflow.financial.application.port.in.FinancialExpenseQueryUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ApproveExpenseCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.CreateExpenseCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpensePaymentCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpenseReversalCommand;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseQueryIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final LocalDate BASE_DATE =
            LocalDate.of(2026, 12, 1);

    @Autowired
    private FinancialExpenseUseCase expenses;

    @Autowired
    private FinancialExpenseQueryUseCase queries;

    @Test
    void shouldReadCategoryById() {

        var category = categoryA("Marketing");

        var result = queries.getCategory(
                tenantA.tenantId(),
                category.id()
        );

        assertEquals(category, result);
    }

    @Test
    void shouldRejectForeignCategory() {

        var category = categoryA("Marketing");

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.getCategory(
                        tenantB.tenantId(),
                        category.id()
                )
        );

        assertEquals(
                Code.CATEGORY_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldListOnlyCategoriesFromCurrentTenant() {

        var first = categoryA("Marketing");

        expenses.createCategory(
                tenantB.tenantId(),
                "Manutencao",
                null
        );

        var result = queries.findCategories(
                tenantA.tenantId(),
                null,
                0,
                20
        );

        assertEquals(1, result.content().size());

        assertEquals(
                first.id(),
                result.content().getFirst().id()
        );

        assertFalse(result.hasNext());
    }

    @Test
    void shouldFilterActiveAndInactiveCategories() {

        var active = categoryA("Marketing");

        var inactive = categoryA("Manutencao");

        expenses.changeCategoryStatus(
                tenantA.tenantId(),
                inactive.id(),
                false
        );

        var activeResult = queries.findCategories(
                tenantA.tenantId(),
                true,
                0,
                20
        );

        var inactiveResult = queries.findCategories(
                tenantA.tenantId(),
                false,
                0,
                20
        );

        assertEquals(1, activeResult.content().size());

        assertEquals(
                active.id(),
                activeResult.content().getFirst().id()
        );

        assertEquals(1, inactiveResult.content().size());

        assertEquals(
                inactive.id(),
                inactiveResult.content().getFirst().id()
        );
    }

    @Test
    void shouldPaginateCategoriesWithoutDuplicatingRecords() {

        categoryA("Aluguel");
        categoryA("Energia");
        categoryA("Marketing");

        var first = queries.findCategories(
                tenantA.tenantId(),
                null,
                0,
                2
        );

        var second = queries.findCategories(
                tenantA.tenantId(),
                null,
                1,
                2
        );

        assertEquals(2, first.content().size());
        assertTrue(first.hasNext());

        assertEquals(1, second.content().size());
        assertFalse(second.hasNext());

        assertEquals(
                "Aluguel",
                first.content().get(0).name()
        );

        assertEquals(
                "Energia",
                first.content().get(1).name()
        );

        assertEquals(
                "Marketing",
                second.content().getFirst().name()
        );
    }

    @Test
    void shouldFilterExpensesByCategory() {

        var marketing = categoryA("Marketing");

        var maintenance = categoryA("Manutencao");

        var expected = expenseA(
                marketing.id(),
                BASE_DATE
        );

        expenseA(
                maintenance.id(),
                BASE_DATE
        );

        var result = queries.findExpenses(
                tenantA.tenantId(),
                marketing.id(),
                null,
                null,
                null,
                0,
                20
        );

        assertEquals(1, result.content().size());

        assertEquals(
                expected.id(),
                result.content().getFirst().id()
        );
    }

    @Test
    void shouldFilterExpensesByStatus() {

        var category = categoryA("Marketing");

        var pending = expenseA(
                category.id(),
                BASE_DATE
        );

        var approved = expenseA(
                category.id(),
                BASE_DATE.plusDays(1)
        );

        approve(approved.id());

        var result = queries.findExpenses(
                tenantA.tenantId(),
                null,
                ExpenseStatus.PENDING_APPROVAL,
                null,
                null,
                0,
                20
        );

        assertEquals(1, result.content().size());

        assertEquals(
                pending.id(),
                result.content().getFirst().id()
        );
    }

    @Test
    void shouldIncludeBothDueDateBoundaries() {

        var category = categoryA("Marketing");

        expenseA(
                category.id(),
                BASE_DATE.minusDays(1)
        );

        var first = expenseA(
                category.id(),
                BASE_DATE
        );

        var last = expenseA(
                category.id(),
                BASE_DATE.plusDays(10)
        );

        expenseA(
                category.id(),
                BASE_DATE.plusDays(11)
        );

        var result = queries.findExpenses(
                tenantA.tenantId(),
                null,
                null,
                BASE_DATE,
                BASE_DATE.plusDays(10),
                0,
                20
        );

        assertEquals(2, result.content().size());

        assertEquals(
                first.id(),
                result.content().get(0).id()
        );

        assertEquals(
                last.id(),
                result.content().get(1).id()
        );
    }

    @Test
    void shouldCombineCategoryStatusAndDueDateFilters() {

        var category = categoryA("Marketing");

        var otherCategory = categoryA("Energia");

        var expected = expenseA(
                category.id(),
                BASE_DATE.plusDays(2)
        );

        approve(expected.id());

        expenseA(
                category.id(),
                BASE_DATE.plusDays(3)
        );

        var other = expenseA(
                otherCategory.id(),
                BASE_DATE.plusDays(2)
        );

        approve(other.id());

        var result = queries.findExpenses(
                tenantA.tenantId(),
                category.id(),
                ExpenseStatus.APPROVED,
                BASE_DATE,
                BASE_DATE.plusDays(5),
                0,
                20
        );

        assertEquals(1, result.content().size());

        assertEquals(
                expected.id(),
                result.content().getFirst().id()
        );
    }

    @Test
    void shouldNotListExpensesFromAnotherTenant() {

        var category = categoryA("Marketing");

        expenseA(
                category.id(),
                BASE_DATE
        );

        var result = queries.findExpenses(
                tenantB.tenantId(),
                null,
                null,
                null,
                null,
                0,
                20
        );

        assertTrue(result.content().isEmpty());
        assertFalse(result.hasNext());
    }

    @Test
    void shouldRejectForeignCategoryFilter() {

        var category = categoryA("Marketing");

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.findExpenses(
                        tenantB.tenantId(),
                        category.id(),
                        null,
                        null,
                        null,
                        0,
                        20
                )
        );

        assertEquals(
                Code.CATEGORY_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectInvalidDueDateRange() {

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.findExpenses(
                        tenantA.tenantId(),
                        null,
                        null,
                        BASE_DATE.plusDays(10),
                        BASE_DATE,
                        0,
                        20
                )
        );

        assertEquals(
                Code.INVALID_OPERATION,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectInvalidPaginationParameters() {

        int[][] invalid = {
                {-1, 20},
                {0, 0},
                {0, 101},
                {1001, 100}
        };

        for (int[] parameters : invalid) {

            var exception = assertThrows(
                    FinancialExpenseApplicationException.class,
                    () -> queries.findCategories(
                            tenantA.tenantId(),
                            null,
                            parameters[0],
                            parameters[1]
                    )
            );

            assertEquals(
                    Code.INVALID_OPERATION,
                    exception.getCode()
            );
        }
    }

    @Test
    void shouldPaginateExpensePayments() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        approve(expense.id());

        var first = pay(expense.id(), "30.00");
        var second = pay(expense.id(), "40.00");

        var page0 = queries.findPayments(
                tenantA.tenantId(),
                expense.id(),
                0,
                1
        );

        var page1 = queries.findPayments(
                tenantA.tenantId(),
                expense.id(),
                1,
                1
        );

        assertTrue(page0.hasNext());
        assertFalse(page1.hasNext());

        assertEquals(1, page0.content().size());
        assertEquals(1, page1.content().size());

        var actualIds = java.util.Set.of(
                page0.content().getFirst().id(),
                page1.content().getFirst().id()
        );

        assertEquals(
                java.util.Set.of(first.id(), second.id()),
                actualIds
        );
    }

    @Test
    void shouldRejectForeignExpensePaymentQuery() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.findPayments(
                        tenantB.tenantId(),
                        expense.id(),
                        0,
                        20
                )
        );

        assertEquals(
                Code.EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldPaginateExpenseReversals() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        approve(expense.id());

        var payment = pay(expense.id(), "100.00");

        var first = reverse(payment.id(), "10.00");
        var second = reverse(payment.id(), "20.00");

        var page0 = queries.findReversals(
                tenantA.tenantId(),
                payment.id(),
                0,
                1
        );

        var page1 = queries.findReversals(
                tenantA.tenantId(),
                payment.id(),
                1,
                1
        );

        assertTrue(page0.hasNext());
        assertFalse(page1.hasNext());

        assertEquals(1, page0.content().size());
        assertEquals(1, page1.content().size());

        assertEquals(
                java.util.Set.of(first.id(), second.id()),
                java.util.Set.of(
                        page0.content().getFirst().id(),
                        page1.content().getFirst().id()
                )
        );
    }

    @Test
    void shouldRejectForeignPaymentReversalQuery() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        approve(expense.id());

        var payment = pay(expense.id(), "100.00");

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.findReversals(
                        tenantB.tenantId(),
                        payment.id(),
                        0,
                        20
                )
        );

        assertEquals(
                Code.EXPENSE_PAYMENT_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldReturnHistoryOrderedByDescendingVersion() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        approve(expense.id());

        var payment = pay(expense.id(), "100.00");

        reverse(payment.id(), "20.00");

        var result = queries.findHistory(
                tenantA.tenantId(),
                expense.id(),
                0,
                20
        );

        assertEquals(4, result.content().size());

        assertEquals(
                java.util.List.of(3L, 2L, 1L, 0L),
                result.content()
                        .stream()
                        .map(FinancialExpenseHistory::expenseVersion)
                        .toList()
        );

        assertEquals(
                ExpenseEventType.PAYMENT_REVERSED,
                result.content().getFirst().eventType()
        );

        assertEquals(
                ExpenseEventType.CREATED,
                result.content().getLast().eventType()
        );
    }

    @Test
    void shouldRejectForeignExpenseHistoryQuery() {

        var category = categoryA("Marketing");

        var expense = expenseA(
                category.id(),
                BASE_DATE
        );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> queries.findHistory(
                        tenantB.tenantId(),
                        expense.id(),
                        0,
                        20
                )
        );

        assertEquals(
                Code.EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldReturnEmptyPageWhenOffsetExceedsAvailableRows() {

        categoryA("Marketing");

        var result = queries.findCategories(
                tenantA.tenantId(),
                null,
                10,
                20
        );

        assertTrue(result.content().isEmpty());
        assertFalse(result.hasNext());
        assertEquals(10, result.page());
        assertEquals(20, result.size());
    }

    private FinancialExpenseCategory categoryA(
            String name
    ) {

        return expenses.createCategory(
                tenantA.tenantId(),
                name,
                null
        );
    }

    private FinancialExpense expenseA(
            UUID categoryId,
            LocalDate dueDate
    ) {

        return expenses.createExpense(
                new CreateExpenseCommand(
                        tenantA.tenantId(),
                        categoryId,
                        managerA,
                        "Despesa de integracao",
                        null,
                        null,
                        null,
                        money("150.00"),
                        dueDate,
                        dueDate,
                        key()
                )
        ).value();
    }

    private void approve(UUID expenseId) {

        expenses.approveExpense(
                new ApproveExpenseCommand(
                        tenantA.tenantId(),
                        expenseId,
                        managerA,
                        key()
                )
        );
    }

    private FinancialExpensePayment pay(
            UUID expenseId,
            String amount
    ) {

        return expenses.registerPayment(
                new ExpensePaymentCommand(
                        tenantA.tenantId(),
                        expenseId,
                        managerA,
                        money(amount),
                        PaymentMethod.PIX,
                        null,
                        null,
                        key()
                )
        ).value();
    }

    private FinancialExpenseReversal reverse(
            UUID paymentId,
            String amount
    ) {

        return expenses.registerReversal(
                new ExpenseReversalCommand(
                        tenantA.tenantId(),
                        paymentId,
                        managerA,
                        money(amount),
                        "Reversao de integracao",
                        null,
                        key()
                )
        ).value();
    }

    private static Money money(String amount) {

        return Money.of(new BigDecimal(amount));
    }

    private static String key() {

        return UUID.randomUUID().toString();
    }
}
