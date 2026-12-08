package com.spaflow.financial.domain;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialExpenseDomainTest {

    private static final UUID TENANT = UUID.randomUUID();

    private static final UUID ACTOR = UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    private static final Instant LATER =
            NOW.plusSeconds(60);

    private static final String FINGERPRINT =
            "a".repeat(64);

    private static final FinancialTotal ZERO =
            FinancialTotal.ZERO;

    @Test
    void shouldCreateActiveCategory() {

        FinancialExpenseCategory category = category();

        assertTrue(category.active());
        assertEquals(TENANT, category.tenantId());
        assertEquals("Energia", category.name());
    }

    @Test
    void shouldNormalizeCategoryName() {

        FinancialExpenseCategory category =
                FinancialExpenseCategory.create(
                        TENANT,
                        "  Energia  ",
                        "  ",
                        NOW
                );

        assertEquals("Energia", category.name());
        assertNull(category.description());
    }

    @Test
    void shouldRejectBlankCategoryName() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseCategory.create(
                        TENANT,
                        " ",
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldDeactivateAndReactivateCategory() {

        FinancialExpenseCategory inactive =
                category().deactivate(LATER);

        assertFalse(inactive.active());

        FinancialExpenseCategory active =
                inactive.activate(LATER.plusSeconds(1));

        assertTrue(active.active());
        assertEquals(inactive.id(), active.id());
    }

    @Test
    void shouldCreatePendingExpense() {

        FinancialExpense expense = expense();

        assertEquals(
                ExpenseStatus.PENDING_APPROVAL,
                expense.status()
        );

        assertEquals(0L, expense.version());
        assertEquals(ACTOR, expense.createdBy());
        assertEquals("Energia", expense.categoryNameSnapshot());
    }

    @Test
    void shouldRejectInactiveCategory() {

        FinancialExpenseCategory inactive =
                category().deactivate(NOW);

        assertThrows(
                FinancialDomainException.class,
                () -> expense(inactive, money("1000"))
        );
    }

    @Test
    void shouldRejectCategoryFromAnotherTenant() {

        FinancialExpenseCategory other =
                FinancialExpenseCategory.create(
                        UUID.randomUUID(),
                        "Energia",
                        null,
                        NOW
                );

        assertThrows(
                FinancialDomainException.class,
                () -> expense(other, money("1000"))
        );
    }

    @Test
    void shouldRejectZeroExpense() {

        assertThrows(
                FinancialDomainException.class,
                () -> expense(category(), Money.ZERO)
        );
    }

    @Test
    void shouldApproveExpense() {

        FinancialExpense approved = approved();

        assertEquals(
                ExpenseStatus.APPROVED,
                approved.status()
        );

        assertEquals(1L, approved.version());
        assertEquals(ACTOR, approved.approvedBy());
        assertEquals(LATER, approved.approvedAt());
    }

    @Test
    void shouldRejectDuplicateApproval() {

        assertThrows(
                FinancialDomainException.class,
                () -> approved().approve(
                        ACTOR,
                        LATER.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectPaymentBeforeApproval() {

        assertThrows(
                FinancialDomainException.class,
                () -> expense().registerPayment(
                        money("100"),
                        ZERO,
                        ZERO,
                        LATER
                )
        );
    }

    @Test
    void shouldRegisterPartialPayment() {

        FinancialExpense paid =
                approved().registerPayment(
                        money("400"),
                        ZERO,
                        ZERO,
                        LATER
                );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                paid.status()
        );

        assertEquals(2L, paid.version());
    }

    @Test
    void shouldRegisterFullPayment() {

        FinancialExpense paid =
                approved().registerPayment(
                        money("1000"),
                        ZERO,
                        ZERO,
                        LATER
                );

        assertEquals(
                ExpenseStatus.PAID,
                paid.status()
        );
    }

    @Test
    void shouldRejectOverpayment() {

        assertThrows(
                FinancialDomainException.class,
                () -> approved().registerPayment(
                        money("1000.01"),
                        ZERO,
                        ZERO,
                        LATER
                )
        );
    }

    @Test
    void shouldRejectPaymentForPaidExpense() {

        FinancialExpense paid = fullyPaid();

        assertThrows(
                FinancialDomainException.class,
                () -> paid.registerPayment(
                        money("1"),
                        total("1000"),
                        ZERO,
                        LATER
                )
        );
    }

    @Test
    void shouldReopenExpenseAfterPartialReversal() {

        FinancialExpense reopened =
                fullyPaid().registerReversal(
                        money("200"),
                        total("1000"),
                        ZERO,
                        LATER
                );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                reopened.status()
        );

        assertEquals(3L, reopened.version());
    }

    @Test
    void shouldReturnToApprovedAfterFullReversal() {

        FinancialExpense reopened =
                fullyPaid().registerReversal(
                        money("1000"),
                        total("1000"),
                        ZERO,
                        LATER
                );

        assertEquals(
                ExpenseStatus.APPROVED,
                reopened.status()
        );
    }

    @Test
    void shouldRejectReversalAboveNetPaid() {

        assertThrows(
                FinancialDomainException.class,
                () -> fullyPaid().registerReversal(
                        money("1000.01"),
                        total("1000"),
                        ZERO,
                        LATER
                )
        );
    }

    @Test
    void shouldCancelPendingExpense() {

        FinancialExpense cancelled =
                expense().cancel(
                        ACTOR,
                        "Despesa duplicada",
                        ZERO,
                        ZERO,
                        LATER
                );

        assertEquals(
                ExpenseStatus.CANCELLED,
                cancelled.status()
        );

        assertEquals(ACTOR, cancelled.cancelledBy());

        assertEquals(
                "Despesa duplicada",
                cancelled.cancellationReason()
        );
    }

    @Test
    void shouldRejectCancellationOfPaidExpense() {

        assertThrows(
                FinancialDomainException.class,
                () -> fullyPaid().cancel(
                        ACTOR,
                        "Cancelamento",
                        total("1000"),
                        ZERO,
                        LATER
                )
        );
    }

    @Test
    void shouldCancelExpenseAfterFullReversal() {

        FinancialExpense reopened =
                fullyPaid().registerReversal(
                        money("1000"),
                        total("1000"),
                        ZERO,
                        LATER
                );

        FinancialExpense cancelled =
                reopened.cancel(
                        ACTOR,
                        "Obrigação cancelada",
                        total("1000"),
                        total("1000"),
                        LATER
                );

        assertEquals(
                ExpenseStatus.CANCELLED,
                cancelled.status()
        );
    }

    @Test
    void shouldRejectReversalAboveIndividualPayment() {

        FinancialExpensePayment payment = payment();

        assertThrows(
                FinancialDomainException.class,
                () -> payment.validateReversal(
                        money("301"),
                        total("200")
                )
        );
    }

    @Test
    void shouldRejectReversalBeforePaymentDate() {

        FinancialExpensePayment payment = payment();

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialExpenseReversal.create(
                        payment,
                        money("100"),
                        ZERO,
                        "Reversão",
                        UUID.randomUUID().toString(),
                        FINGERPRINT,
                        NOW.minusSeconds(1),
                        ACTOR,
                        LATER
                )
        );
    }

    @Test
    void shouldCreateApprovalHistory() {

        FinancialExpense pending = expense();

        FinancialExpense approved =
                pending.approve(ACTOR, LATER);

        FinancialExpenseHistory history =
                FinancialExpenseHistory.create(
                        pending,
                        approved,
                        ExpenseEventType.APPROVED,
                        null,
                        null,
                        null,
                        UUID.randomUUID().toString(),
                        FINGERPRINT,
                        ACTOR,
                        LATER
                );

        assertEquals(
                ExpenseStatus.PENDING_APPROVAL,
                history.previousStatus()
        );

        assertEquals(
                ExpenseStatus.APPROVED,
                history.newStatus()
        );

        assertEquals(1L, history.expenseVersion());
        assertEquals(TENANT, history.tenantId());
    }

    private FinancialExpenseCategory category() {

        return FinancialExpenseCategory.create(
                TENANT,
                "Energia",
                "Despesas de energia elétrica",
                NOW
        );
    }

    private FinancialExpense expense() {

        return expense(
                category(),
                money("1000")
        );
    }

    private FinancialExpense expense(
            FinancialExpenseCategory category,
            Money amount
    ) {

        return FinancialExpense.create(
                TENANT,
                category,
                "Conta de energia",
                "Fornecedor de energia",
                "FAT-001",
                null,
                amount,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 15),
                UUID.randomUUID().toString(),
                FINGERPRINT,
                ACTOR,
                NOW
        );
    }

    private FinancialExpense approved() {

        return expense().approve(ACTOR, LATER);
    }

    private FinancialExpense fullyPaid() {

        return approved().registerPayment(
                money("1000"),
                ZERO,
                ZERO,
                LATER
        );
    }

    private FinancialExpensePayment payment() {

        return FinancialExpensePayment.create(
                TENANT,
                UUID.randomUUID(),
                money("500"),
                PaymentMethod.PIX,
                UUID.randomUUID().toString(),
                FINGERPRINT,
                null,
                NOW,
                ACTOR,
                LATER
        );
    }

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }

    private FinancialTotal total(String value) {

        return FinancialTotal.of(
                new BigDecimal(value)
        );
    }
}
