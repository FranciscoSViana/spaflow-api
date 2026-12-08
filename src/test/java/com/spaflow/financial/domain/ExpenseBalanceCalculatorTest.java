package com.spaflow.financial.domain;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.ExpenseBalance;
import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.FinancialTotal;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.service.ExpenseBalanceCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExpenseBalanceCalculatorTest {

    @Test
    void shouldCalculatePendingApprovalExpense() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "0.00",
                "0.00",
                ExpenseStatus.PENDING_APPROVAL
        );

        assertEquals(
                ExpenseStatus.PENDING_APPROVAL,
                balance.status()
        );

        assertEquals(
                money("1000.00"),
                balance.outstandingAmount()
        );

        assertEquals(
                Money.ZERO,
                balance.payableAmount()
        );
    }

    @Test
    void shouldCalculateApprovedExpense() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "0.00",
                "0.00",
                ExpenseStatus.APPROVED
        );

        assertEquals(
                ExpenseStatus.APPROVED,
                balance.status()
        );

        assertEquals(
                money("1000.00"),
                balance.payableAmount()
        );
    }

    @Test
    void shouldCalculatePartialPayment() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "300.00",
                "0.00",
                ExpenseStatus.APPROVED
        );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                balance.status()
        );

        assertEquals(
                money("300.00"),
                balance.netPaid()
        );

        assertEquals(
                money("700.00"),
                balance.payableAmount()
        );
    }

    @Test
    void shouldCalculateFullPayment() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "1000.00",
                "0.00",
                ExpenseStatus.APPROVED
        );

        assertEquals(
                ExpenseStatus.PAID,
                balance.status()
        );

        assertEquals(
                Money.ZERO,
                balance.outstandingAmount()
        );

        assertEquals(
                Money.ZERO,
                balance.payableAmount()
        );
    }

    @Test
    void shouldReopenPaidExpenseAfterPartialReversal() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "1000.00",
                "250.00",
                ExpenseStatus.PAID
        );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                balance.status()
        );

        assertEquals(
                money("750.00"),
                balance.netPaid()
        );

        assertEquals(
                money("250.00"),
                balance.payableAmount()
        );
    }

    @Test
    void shouldReturnToApprovedAfterFullReversal() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "1000.00",
                "1000.00",
                ExpenseStatus.PAID
        );

        assertEquals(
                ExpenseStatus.APPROVED,
                balance.status()
        );

        assertEquals(
                Money.ZERO,
                balance.netPaid()
        );

        assertEquals(
                money("1000.00"),
                balance.payableAmount()
        );
    }

    @Test
    void shouldCalculateMultiplePaymentAndReversalCycles() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "2500.00",
                "1700.00",
                ExpenseStatus.PARTIALLY_PAID
        );

        assertEquals(
                money("800.00"),
                balance.netPaid()
        );

        assertEquals(
                money("200.00"),
                balance.outstandingAmount()
        );

        assertEquals(
                ExpenseStatus.PARTIALLY_PAID,
                balance.status()
        );
    }

    @Test
    void shouldSupportAccumulatedTotalsAboveMoneyLimit() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "20000000000.00",
                "19999999500.00",
                ExpenseStatus.PARTIALLY_PAID
        );

        assertEquals(
                money("500.00"),
                balance.netPaid()
        );

        assertEquals(
                money("500.00"),
                balance.outstandingAmount()
        );
    }

    @Test
    void shouldRejectOverpayment() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "1000.01",
                        "0.00",
                        ExpenseStatus.APPROVED
                )
        );
    }

    @Test
    void shouldRejectReversalAboveTotalPaid() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "500.00",
                        "500.01",
                        ExpenseStatus.PARTIALLY_PAID
                )
        );
    }

    @Test
    void shouldRejectPaymentForPendingApprovalExpense() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "100.00",
                        "0.00",
                        ExpenseStatus.PENDING_APPROVAL
                )
        );
    }

    @Test
    void shouldRejectPaymentHistoryForPendingApprovalExpense() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "100.00",
                        "100.00",
                        ExpenseStatus.PENDING_APPROVAL
                )
        );
    }

    @Test
    void shouldRejectCancelledExpenseWithNetPayments() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "100.00",
                        "0.00",
                        ExpenseStatus.CANCELLED
                )
        );
    }

    @Test
    void shouldPreserveCancelledExpenseWithoutPayments() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "0.00",
                "0.00",
                ExpenseStatus.CANCELLED
        );

        assertEquals(
                ExpenseStatus.CANCELLED,
                balance.status()
        );

        assertEquals(
                Money.ZERO,
                balance.payableAmount()
        );
    }

    @Test
    void shouldPreserveCancelledExpenseWithFullyReversedPayments() {

        ExpenseBalance balance = calculate(
                "1000.00",
                "1000.00",
                "1000.00",
                ExpenseStatus.CANCELLED
        );

        assertEquals(
                ExpenseStatus.CANCELLED,
                balance.status()
        );

        assertEquals(
                Money.ZERO,
                balance.netPaid()
        );

        assertEquals(
                Money.ZERO,
                balance.payableAmount()
        );
    }

    @Test
    void shouldRejectZeroExpenseAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "0.00",
                        "0.00",
                        "0.00",
                        ExpenseStatus.APPROVED
                )
        );
    }

    @Test
    void shouldRejectNullStatus() {

        assertThrows(
                FinancialDomainException.class,
                () -> calculate(
                        "1000.00",
                        "0.00",
                        "0.00",
                        null
                )
        );
    }

    @Test
    void shouldRejectInconsistentBalance() {

        assertThrows(
                FinancialDomainException.class,
                () -> new ExpenseBalance(
                        money("1000.00"),
                        total("500.00"),
                        total("0.00"),
                        money("400.00"),
                        money("600.00"),
                        ExpenseStatus.PARTIALLY_PAID
                )
        );
    }

    private ExpenseBalance calculate(

            String amount,
            String paid,
            String reversed,
            ExpenseStatus status

    ) {

        return ExpenseBalanceCalculator.calculate(
                money(amount),
                total(paid),
                total(reversed),
                status
        );
    }

    private Money money(String value) {

        return Money.of(
                new BigDecimal(value)
        );
    }

    private FinancialTotal total(String value) {

        return FinancialTotal.of(
                new BigDecimal(value)
        );
    }
}
