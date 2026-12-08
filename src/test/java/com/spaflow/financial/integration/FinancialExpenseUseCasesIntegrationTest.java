package com.spaflow.financial.integration;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.exception.FinancialExpenseApplicationException;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.*;
import com.spaflow.financial.application.port.out.FinancialExpenseHistoryRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialExpensePaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialExpenseReversalRepositoryPort;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseUseCasesIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialExpenseUseCase financialExpenses;

    @Autowired
    private FinancialExpenseHistoryRepositoryPort histories;

    @Autowired
    private FinancialExpensePaymentRepositoryPort payments;

    @Autowired
    private FinancialExpenseReversalRepositoryPort reversals;

    // =========================================================
    // CATEGORIAS
    // =========================================================

    @Test
    void shouldCreateCategory() {

        FinancialExpenseCategory category =
                category();

        assertNotNull(category.id());
        assertTrue(category.active());

        assertEquals(
                tenantA.tenantId(),
                category.tenantId()
        );
    }

    @Test
    void shouldRejectDuplicateCategory() {

        FinancialExpenseCategory category =
                category();

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.createCategory(
                        tenantA.tenantId(),
                        category.name(),
                        null
                )
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .CATEGORY_ALREADY_EXISTS,
                exception.getCode()
        );
    }

    @Test
    void shouldAllowSameCategoryNameInDifferentTenants() {

        FinancialExpenseCategory first =
                category();

        FinancialExpenseCategory second =
                financialExpenses.createCategory(
                        tenantB.tenantId(),
                        first.name(),
                        null
                );

        assertNotEquals(
                first.id(),
                second.id()
        );
    }

    @Test
    void shouldUpdateCategory() {

        FinancialExpenseCategory category =
                category();

        FinancialExpenseCategory updated =
                financialExpenses.updateCategory(
                        tenantA.tenantId(),
                        category.id(),
                        "Atualizada-" + key(),
                        "Descrição atualizada"
                );

        assertEquals(
                category.id(),
                updated.id()
        );

        assertEquals(
                "Descrição atualizada",
                updated.description()
        );

        assertNotEquals(
                category.name(),
                updated.name()
        );
    }

    @Test
    void shouldDeactivateAndReactivateCategory() {

        FinancialExpenseCategory category =
                category();

        FinancialExpenseCategory inactive =
                financialExpenses.changeCategoryStatus(
                        tenantA.tenantId(),
                        category.id(),
                        false
                );

        assertFalse(inactive.active());

        FinancialExpenseCategory active =
                financialExpenses.changeCategoryStatus(
                        tenantA.tenantId(),
                        category.id(),
                        true
                );

        assertTrue(active.active());
    }

    @Test
    void shouldRejectCategoryMutationFromAnotherTenant() {

        FinancialExpenseCategory category =
                category();

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.changeCategoryStatus(
                        tenantB.tenantId(),
                        category.id(),
                        false
                )
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .CATEGORY_NOT_FOUND,
                exception.getCode()
        );
    }

    // =========================================================
    // CRIAÇÃO
    // =========================================================

    @Test
    void shouldCreateExpenseWithInitialHistory() {

        FinancialExpense expense =
                expense();

        assertEquals(
                ExpenseStatus.PENDING_APPROVAL,
                expense.status()
        );

        assertEquals(0L, expense.version());

        var history = histories.findByExpenseId(
                tenantA.tenantId(),
                expense.id(),
                20,
                0
        );

        assertEquals(1, history.size());

        assertEquals(
                ExpenseEventType.CREATED,
                history.getFirst().eventType()
        );

        assertEquals(
                managerA,
                history.getFirst().actorId()
        );
    }

    @Test
    void shouldReplayExpenseCreation() {

        CreateExpenseCommand command =
                createCommand(category(), key());

        var first =
                financialExpenses.createExpense(command);

        var second =
                financialExpenses.createExpense(command);

        assertFalse(first.replayed());
        assertTrue(second.replayed());

        assertEquals(
                first.value().id(),
                second.value().id()
        );

        assertEquals(
                1,
                histories.findByExpenseId(
                        tenantA.tenantId(),
                        first.value().id(),
                        20,
                        0
                ).size()
        );
    }

    @Test
    void shouldRejectInactiveCategory() {

        FinancialExpenseCategory category =
                category();

        financialExpenses.changeCategoryStatus(
                tenantA.tenantId(),
                category.id(),
                false
        );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.createExpense(
                        createCommand(category, key())
                )
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .CATEGORY_INACTIVE,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectCategoryFromAnotherTenant() {

        FinancialExpenseCategory category =
                financialExpenses.createCategory(
                        tenantB.tenantId(),
                        "Categoria-" + key(),
                        null
                );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.createExpense(
                        createCommand(category, key())
                )
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .CATEGORY_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldPreserveCategoryNameSnapshot() {

        FinancialExpenseCategory category =
                category();

        FinancialExpense expense =
                financialExpenses.createExpense(
                        createCommand(category, key())
                ).value();

        financialExpenses.updateCategory(
                tenantA.tenantId(),
                category.id(),
                "Novo nome-" + key(),
                null
        );

        ExpenseDetails details =
                financialExpenses.getExpense(
                        tenantA.tenantId(),
                        expense.id()
                );

        assertEquals(
                category.name(),
                details.expense().categoryNameSnapshot()
        );
    }

    // =========================================================
    // APROVAÇÃO
    // =========================================================

    @Test
    void shouldApproveExpense() {

        FinancialExpense expense =
                expense();

        var result =
                financialExpenses.approveExpense(
                        approvalCommand(expense, key())
                );

        assertFalse(result.replayed());

        assertEquals(
                ExpenseEventType.APPROVED,
                result.value().eventType()
        );

        assertEquals(
                ExpenseStatus.APPROVED,
                details(expense).expense().status()
        );

        assertEquals(
                1L,
                details(expense).expense().version()
        );
    }

    @Test
    void shouldReplayApproval() {

        FinancialExpense expense =
                expense();

        ApproveExpenseCommand command =
                approvalCommand(expense, key());

        var first =
                financialExpenses.approveExpense(command);

        var second =
                financialExpenses.approveExpense(command);

        assertTrue(second.replayed());

        assertEquals(
                first.value().id(),
                second.value().id()
        );

        assertEquals(
                1L,
                details(expense).expense().version()
        );
    }

    @Test
    void shouldRejectSecondApprovalWithDifferentKey() {

        FinancialExpense expense =
                approvedExpense();

        assertThrows(
                FinancialDomainException.class,
                () -> financialExpenses.approveExpense(
                        approvalCommand(expense, key())
                )
        );
    }

    // =========================================================
    // PAGAMENTOS
    // =========================================================

    @Test
    void shouldRegisterPartialPayment() {

        FinancialExpense expense =
                approvedExpense();

        var result =
                financialExpenses.registerPayment(
                        paymentCommand(
                                expense,
                                "300",
                                key()
                        )
                );

        assertFalse(result.replayed());

        ExpenseDetails details =
                details(expense);

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                details.expense().status()
        );

        assertAmount(
                "300.00",
                details.balance().netPaid().amount()
        );

        assertAmount(
                "700.00",
                details.balance().outstandingAmount().amount()
        );
    }

    @Test
    void shouldRegisterFullPayment() {

        FinancialExpense expense =
                approvedExpense();

        pay(expense, "1000");

        ExpenseDetails details =
                details(expense);

        assertEquals(
                ExpenseStatus.PAID,
                details.expense().status()
        );

        assertAmount(
                "0.00",
                details.balance().outstandingAmount().amount()
        );
    }

    @Test
    void shouldRejectPaymentBeforeApproval() {

        FinancialExpense expense =
                expense();

        assertThrows(
                FinancialDomainException.class,
                () -> pay(expense, "100")
        );
    }

    @Test
    void shouldRejectOverpayment() {

        FinancialExpense expense =
                approvedExpense();

        pay(expense, "700");

        assertThrows(
                FinancialDomainException.class,
                () -> pay(expense, "300.01")
        );

        assertAmount(
                "700.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldReplayPaymentWithoutDuplicatingAmount() {

        FinancialExpense expense =
                approvedExpense();

        ExpensePaymentCommand command =
                paymentCommand(
                        expense,
                        "400",
                        key()
                );

        var first =
                financialExpenses.registerPayment(command);

        var second =
                financialExpenses.registerPayment(command);

        assertTrue(second.replayed());

        assertEquals(
                first.value().id(),
                second.value().id()
        );

        assertAmount(
                "400.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldRejectPaymentIdempotencyConflict() {

        FinancialExpense expense =
                approvedExpense();

        String key = key();

        financialExpenses.registerPayment(
                paymentCommand(expense, "100", key)
        );

        var exception = assertThrows(
                FinancialApplicationException.class,
                () -> financialExpenses.registerPayment(
                        paymentCommand(
                                expense,
                                "200",
                                key
                        )
                )
        );

        assertEquals(
                FinancialApplicationException.Code
                        .IDEMPOTENCY_CONFLICT,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectFuturePaymentDate() {

        FinancialExpense expense =
                approvedExpense();

        ExpensePaymentCommand command =
                new ExpensePaymentCommand(
                        tenantA.tenantId(),
                        expense.id(),
                        managerA,
                        money("100"),
                        PaymentMethod.PIX,
                        null,
                        Instant.now().plusSeconds(3600),
                        key()
                );

        assertThrows(
                FinancialDomainException.class,
                () -> financialExpenses.registerPayment(command)
        );
    }

    // =========================================================
    // REVERSÕES
    // =========================================================

    @Test
    void shouldReopenPaidExpenseAfterPartialReversal() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "1000");

        reverse(payment, "250");

        ExpenseDetails details =
                details(expense);

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                details.expense().status()
        );

        assertAmount(
                "750.00",
                details.balance().netPaid().amount()
        );

        assertAmount(
                "250.00",
                details.balance().outstandingAmount().amount()
        );
    }

    @Test
    void shouldReturnExpenseToApprovedAfterFullReversal() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "1000");

        reverse(payment, "1000");

        ExpenseDetails details =
                details(expense);

        assertEquals(
                ExpenseStatus.APPROVED,
                details.expense().status()
        );

        assertAmount(
                "0.00",
                details.balance().netPaid().amount()
        );
    }

    @Test
    void shouldRejectReversalAboveIndividualPayment() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment first =
                pay(expense, "300");

        pay(expense, "700");

        assertThrows(
                FinancialDomainException.class,
                () -> reverse(first, "300.01")
        );
    }

    @Test
    void shouldRejectAccumulatedExcessiveReversal() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "500");

        reverse(payment, "400");

        assertThrows(
                FinancialDomainException.class,
                () -> reverse(payment, "100.01")
        );

        assertAmount(
                "400.00",
                reversals.sumByPaymentId(
                        tenantA.tenantId(),
                        payment.id()
                )
        );
    }

    @Test
    void shouldReplayReversal() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "500");

        ExpenseReversalCommand command =
                reversalCommand(
                        payment,
                        "200",
                        key()
                );

        var first =
                financialExpenses.registerReversal(command);

        var second =
                financialExpenses.registerReversal(command);

        assertTrue(second.replayed());

        assertEquals(
                first.value().id(),
                second.value().id()
        );

        assertAmount(
                "200.00",
                reversals.sumByPaymentId(
                        tenantA.tenantId(),
                        payment.id()
                )
        );
    }

    @Test
    void shouldRejectReversalBeforePayment() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "500");

        ExpenseReversalCommand command =
                new ExpenseReversalCommand(
                        tenantA.tenantId(),
                        payment.id(),
                        managerA,
                        money("100"),
                        "Reversão inválida",
                        payment.paidAt().minusSeconds(1),
                        key()
                );

        assertThrows(
                FinancialDomainException.class,
                () -> financialExpenses.registerReversal(command)
        );
    }

    // =========================================================
    // CANCELAMENTO
    // =========================================================

    @Test
    void shouldCancelPendingExpense() {

        FinancialExpense expense =
                expense();

        financialExpenses.cancelExpense(
                cancellationCommand(expense, key())
        );

        assertEquals(
                ExpenseStatus.CANCELLED,
                details(expense).expense().status()
        );
    }

    @Test
    void shouldCancelApprovedExpenseWithoutPayments() {

        FinancialExpense expense =
                approvedExpense();

        financialExpenses.cancelExpense(
                cancellationCommand(expense, key())
        );

        assertEquals(
                ExpenseStatus.CANCELLED,
                details(expense).expense().status()
        );
    }

    @Test
    void shouldRejectCancellationWithNetPayments() {

        FinancialExpense expense =
                approvedExpense();

        pay(expense, "100");

        assertThrows(
                FinancialDomainException.class,
                () -> financialExpenses.cancelExpense(
                        cancellationCommand(expense, key())
                )
        );
    }

    @Test
    void shouldCancelExpenseAfterFullReversal() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "1000");

        reverse(payment, "1000");

        financialExpenses.cancelExpense(
                cancellationCommand(expense, key())
        );

        assertEquals(
                ExpenseStatus.CANCELLED,
                details(expense).expense().status()
        );

        assertAmount(
                "1000.00",
                payments.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );

        assertAmount(
                "1000.00",
                reversals.sumByExpenseId(
                        tenantA.tenantId(),
                        expense.id()
                )
        );
    }

    @Test
    void shouldReplayCancellation() {

        FinancialExpense expense =
                expense();

        CancelExpenseCommand command =
                cancellationCommand(expense, key());

        var first =
                financialExpenses.cancelExpense(command);

        var second =
                financialExpenses.cancelExpense(command);

        assertTrue(second.replayed());

        assertEquals(
                first.value().id(),
                second.value().id()
        );
    }

    // =========================================================
    // MULTI-TENANT
    // =========================================================

    @Test
    void shouldRejectExpenseReadFromAnotherTenant() {

        FinancialExpense expense =
                expense();

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.getExpense(
                        tenantB.tenantId(),
                        expense.id()
                )
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectApprovalFromAnotherTenant() {

        FinancialExpense expense =
                expense();

        ApproveExpenseCommand command =
                new ApproveExpenseCommand(
                        tenantB.tenantId(),
                        expense.id(),
                        managerB,
                        key()
                );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.approveExpense(command)
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectPaymentFromAnotherTenant() {

        FinancialExpense expense =
                approvedExpense();

        ExpensePaymentCommand command =
                new ExpensePaymentCommand(
                        tenantB.tenantId(),
                        expense.id(),
                        managerB,
                        money("100"),
                        PaymentMethod.PIX,
                        null,
                        null,
                        key()
                );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.registerPayment(command)
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectReversalFromAnotherTenant() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "500");

        ExpenseReversalCommand command =
                new ExpenseReversalCommand(
                        tenantB.tenantId(),
                        payment.id(),
                        managerB,
                        money("100"),
                        "Reversão",
                        null,
                        key()
                );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.registerReversal(command)
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .EXPENSE_PAYMENT_NOT_FOUND,
                exception.getCode()
        );
    }

    @Test
    void shouldRejectCancellationFromAnotherTenant() {

        FinancialExpense expense =
                expense();

        CancelExpenseCommand command =
                new CancelExpenseCommand(
                        tenantB.tenantId(),
                        expense.id(),
                        managerB,
                        "Cancelamento",
                        key()
                );

        var exception = assertThrows(
                FinancialExpenseApplicationException.class,
                () -> financialExpenses.cancelExpense(command)
        );

        assertEquals(
                FinancialExpenseApplicationException.Code
                        .EXPENSE_NOT_FOUND,
                exception.getCode()
        );
    }

    // =========================================================
    // HISTÓRICO
    // =========================================================

    @Test
    void shouldPreserveCompleteExpenseHistory() {

        FinancialExpense expense =
                approvedExpense();

        FinancialExpensePayment payment =
                pay(expense, "1000");

        reverse(payment, "1000");

        financialExpenses.cancelExpense(
                cancellationCommand(expense, key())
        );

        var history = histories.findByExpenseId(
                tenantA.tenantId(),
                expense.id(),
                20,
                0
        );

        assertEquals(5, history.size());

        assertEquals(
                5L,
                history.stream()
                        .map(FinancialExpenseHistory::expenseVersion)
                        .distinct()
                        .count()
        );

        assertEquals(
                4L,
                details(expense).expense().version()
        );

        assertTrue(
                history.stream().anyMatch(event ->
                        event.eventType()
                                == ExpenseEventType.CREATED
                )
        );

        assertTrue(
                history.stream().anyMatch(event ->
                        event.eventType()
                                == ExpenseEventType.APPROVED
                )
        );

        assertTrue(
                history.stream().anyMatch(event ->
                        event.eventType()
                                == ExpenseEventType.PAYMENT_REGISTERED
                )
        );

        assertTrue(
                history.stream().anyMatch(event ->
                        event.eventType()
                                == ExpenseEventType.PAYMENT_REVERSED
                )
        );

        assertTrue(
                history.stream().anyMatch(event ->
                        event.eventType()
                                == ExpenseEventType.CANCELLED
                )
        );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private FinancialExpenseCategory category() {

        return financialExpenses.createCategory(
                tenantA.tenantId(),
                "Energia-" + key(),
                "Despesas operacionais"
        );
    }

    private FinancialExpense expense() {

        return financialExpenses.createExpense(
                createCommand(
                        category(),
                        key()
                )
        ).value();
    }

    private FinancialExpense approvedExpense() {

        FinancialExpense expense =
                expense();

        financialExpenses.approveExpense(
                approvalCommand(
                        expense,
                        key()
                )
        );

        return details(expense).expense();
    }

    private ExpenseDetails details(
            FinancialExpense expense
    ) {

        return financialExpenses.getExpense(
                tenantA.tenantId(),
                expense.id()
        );
    }

    private CreateExpenseCommand createCommand(
            FinancialExpenseCategory category,
            String key
    ) {

        return new CreateExpenseCommand(
                tenantA.tenantId(),
                category.id(),
                managerA,
                "Conta de energia",
                "Fornecedor",
                "FAT-001",
                null,
                money("1000"),
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 15),
                key
        );
    }

    private ApproveExpenseCommand approvalCommand(
            FinancialExpense expense,
            String key
    ) {

        return new ApproveExpenseCommand(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                key
        );
    }

    private ExpensePaymentCommand paymentCommand(
            FinancialExpense expense,
            String amount,
            String key
    ) {

        return new ExpensePaymentCommand(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                money(amount),
                PaymentMethod.PIX,
                null,
                null,
                key
        );
    }

    private ExpenseReversalCommand reversalCommand(
            FinancialExpensePayment payment,
            String amount,
            String key
    ) {

        return new ExpenseReversalCommand(
                tenantA.tenantId(),
                payment.id(),
                managerA,
                money(amount),
                "Devolução do fornecedor",
                null,
                key
        );
    }

    private CancelExpenseCommand cancellationCommand(
            FinancialExpense expense,
            String key
    ) {

        return new CancelExpenseCommand(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                "Obrigação cancelada",
                key
        );
    }

    private FinancialExpensePayment pay(
            FinancialExpense expense,
            String amount
    ) {

        return financialExpenses.registerPayment(
                paymentCommand(
                        expense,
                        amount,
                        key()
                )
        ).value();
    }

    private FinancialExpenseReversal reverse(
            FinancialExpensePayment payment,
            String amount
    ) {

        return financialExpenses.registerReversal(
                reversalCommand(
                        payment,
                        amount,
                        key()
                )
        ).value();
    }

    private Money money(String amount) {

        return Money.of(
                new BigDecimal(amount)
        );
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private void assertAmount(
            String expected,
            BigDecimal actual
    ) {

        assertEquals(
                0,
                new BigDecimal(expected)
                        .compareTo(actual)
        );
    }
}
