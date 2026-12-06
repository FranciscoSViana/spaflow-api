package com.spaflow.financial.domain;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.*;
import com.spaflow.financial.domain.service.ReceivableBalanceCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FinancialDomainTest {

    private static final Instant NOW =
            Instant.parse("2026-12-05T12:00:00Z");

    private static final String FINGERPRINT =
            "a".repeat(64);

    private Money money(String value) {
        return Money.of(new BigDecimal(value));
    }

    private FinancialReceivable receivable() {

        return FinancialReceivable.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                money("180.00"),
                NOW
        );
    }

    private FinancialPayment payment() {

        return FinancialPayment.createManual(
                UUID.randomUUID(),
                UUID.randomUUID(),
                money("100.00"),
                PaymentMethod.PIX,
                "payment-test-01",
                FINGERPRINT,
                null,
                NOW,
                UUID.randomUUID(),
                NOW
        );
    }

    @Test
    void shouldNormalizeMoneyScale() {

        assertEquals(
                new BigDecimal("180.00"),
                money("180").amount()
        );
    }

    @Test
    void shouldRejectNegativeMoney() {

        assertThrows(
                FinancialDomainException.class,
                () -> money("-0.01")
        );
    }

    @Test
    void shouldRejectInvalidPrecision() {

        assertThrows(
                FinancialDomainException.class,
                () -> money("10.001")
        );
    }

    @Test
    void shouldRejectMoneyAboveMaximum() {

        assertThrows(
                FinancialDomainException.class,
                () -> money("10000000000.00")
        );
    }

    @Test
    void shouldCreateOpenReceivable() {

        FinancialReceivable receivable = receivable();

        assertEquals(
                ReceivableStatus.OPEN,
                receivable.status()
        );

        assertEquals(0, receivable.version());

        assertEquals(
                Money.ZERO,
                receivable.discountAmount()
        );
    }

    @Test
    void shouldCreatePaidReceivableWhenAmountIsZero() {

        FinancialReceivable receivable =
                FinancialReceivable.create(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Money.ZERO,
                        NOW
                );

        assertEquals(
                ReceivableStatus.PAID,
                receivable.status()
        );
    }

    @Test
    void shouldCalculatePartialPayment() {

        ReceivableBalance balance =
                receivable().calculateBalance(
                        money("50.00"),
                        Money.ZERO
                );

        assertEquals(
                money("130.00"),
                balance.outstandingAmount()
        );

        assertEquals(
                ReceivableStatus.PARTIALLY_PAID,
                balance.status()
        );
    }

    @Test
    void shouldCalculateFullPayment() {

        ReceivableBalance balance =
                receivable().calculateBalance(
                        money("180.00"),
                        Money.ZERO
                );

        assertEquals(
                Money.ZERO,
                balance.outstandingAmount()
        );

        assertEquals(
                ReceivableStatus.PAID,
                balance.status()
        );
    }

    @Test
    void shouldRejectOverpayment() {

        FinancialReceivable receivable = receivable();

        assertThrows(
                FinancialDomainException.class,
                () -> receivable.validatePayment(
                        money("131.00"),
                        money("50.00"),
                        Money.ZERO
                )
        );
    }

    @Test
    void shouldAcceptExactOutstandingPayment() {

        assertDoesNotThrow(
                () -> receivable().validatePayment(
                        money("130.00"),
                        money("50.00"),
                        Money.ZERO
                )
        );
    }

    @Test
    void shouldRejectZeroPayment() {

        assertThrows(
                FinancialDomainException.class,
                () -> receivable().validatePayment(
                        Money.ZERO,
                        Money.ZERO,
                        Money.ZERO
                )
        );
    }

    @Test
    void shouldApplyDiscountAndIncrementVersion() {

        FinancialReceivable updated =
                receivable().applyDiscount(
                        money("20.00"),
                        money("50.00"),
                        Money.ZERO,
                        NOW.plusSeconds(1)
                );

        assertEquals(1, updated.version());

        assertEquals(
                money("20.00"),
                updated.discountAmount()
        );

        assertEquals(
                money("110.00"),
                updated.calculateBalance(
                        money("50.00"),
                        Money.ZERO
                ).outstandingAmount()
        );
    }

    @Test
    void shouldRejectDiscountAboveOriginalAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> receivable().applyDiscount(
                        money("181.00"),
                        Money.ZERO,
                        Money.ZERO,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectDiscountBelowAlreadyReceivedAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> receivable().applyDiscount(
                        money("50.00"),
                        money("150.00"),
                        Money.ZERO,
                        NOW
                )
        );
    }

    @Test
    void shouldReopenBalanceAfterPartialRefund() {

        FinancialReceivable updated =
                receivable().reconcile(
                        money("180.00"),
                        money("30.00"),
                        NOW
                );

        assertEquals(
                ReceivableStatus.PARTIALLY_PAID,
                updated.status()
        );

        assertEquals(
                money("30.00"),
                updated.calculateBalance(
                        money("180.00"),
                        money("30.00")
                ).outstandingAmount()
        );
    }

    @Test
    void shouldReopenReceivableAfterFullRefund() {

        FinancialReceivable updated =
                receivable().reconcile(
                        money("180.00"),
                        money("180.00"),
                        NOW
                );

        assertEquals(
                ReceivableStatus.OPEN,
                updated.status()
        );
    }

    @Test
    void shouldRejectRefundAboveTotalPaid() {

        assertThrows(
                FinancialDomainException.class,
                () -> ReceivableBalanceCalculator.calculate(
                        money("180.00"),
                        Money.ZERO,
                        money("50.00"),
                        money("51.00"),
                        false
                )
        );
    }

    @Test
    void shouldRejectCancellationWithReceivedAmount() {

        assertThrows(
                FinancialDomainException.class,
                () -> receivable().cancel(
                        money("50.00"),
                        Money.ZERO,
                        NOW
                )
        );
    }

    @Test
    void shouldCancelReceivableWithoutPayments() {

        FinancialReceivable cancelled =
                receivable().cancel(
                        Money.ZERO,
                        Money.ZERO,
                        NOW
                );

        assertEquals(
                ReceivableStatus.CANCELLED,
                cancelled.status()
        );
    }

    @Test
    void shouldRejectPaymentForCancelledReceivable() {

        FinancialReceivable cancelled =
                receivable().cancel(
                        Money.ZERO,
                        Money.ZERO,
                        NOW
                );

        assertThrows(
                FinancialDomainException.class,
                () -> cancelled.validatePayment(
                        money("10.00"),
                        Money.ZERO,
                        Money.ZERO
                )
        );
    }

    @Test
    void shouldCreateManualPayment() {

        FinancialPayment payment = payment();

        assertEquals(
                PaymentSource.MANUAL,
                payment.source()
        );

        assertEquals(
                PaymentMethod.PIX,
                payment.method()
        );

        assertNotNull(payment.createdBy());

        assertNull(payment.provider());

        assertNull(payment.externalReference());
    }

    @Test
    void shouldCalculateRemainingRefundableAmount() {

        assertEquals(
                money("70.00"),
                payment().refundableAmount(
                        money("30.00")
                )
        );
    }

    @Test
    void shouldRejectRefundAbovePaymentBalance() {

        assertThrows(
                FinancialDomainException.class,
                () -> payment().validateRefund(
                        money("71.00"),
                        money("30.00")
                )
        );
    }

    @Test
    void shouldAcceptRemainingRefundableAmount() {

        assertDoesNotThrow(
                () -> payment().validateRefund(
                        money("70.00"),
                        money("30.00")
                )
        );
    }

    @Test
    void shouldRejectRefundWithoutReason() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialRefund.createManual(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        money("10.00"),
                        " ",
                        "refund-test-01",
                        FINGERPRINT,
                        NOW,
                        UUID.randomUUID(),
                        NOW
                )
        );
    }

    @Test
    void shouldRejectManualPaymentWithoutActor() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialPayment.createManual(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        money("50.00"),
                        PaymentMethod.PIX,
                        "payment-test-02",
                        FINGERPRINT,
                        null,
                        NOW,
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectInvalidFingerprint() {

        assertThrows(
                FinancialDomainException.class,
                () -> FinancialPayment.createManual(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        money("50.00"),
                        PaymentMethod.PIX,
                        "payment-test-03",
                        "invalid-fingerprint",
                        null,
                        NOW,
                        UUID.randomUUID(),
                        NOW
                )
        );
    }

    @Test
    void shouldInitializeMoneyZeroConstant() {

        assertNotNull(Money.ZERO);

        assertTrue(Money.ZERO.isZero());

        assertEquals(
                new BigDecimal("0.00"),
                Money.ZERO.amount()
        );
    }

    @Test
    void shouldAcceptMaximumSupportedMoney() {

        Money maximum = money("9999999999.99");

        assertEquals(
                new BigDecimal("9999999999.99"),
                maximum.amount()
        );
    }

    @Test
    void shouldRejectMoneyAdditionOverflow() {

        assertThrows(
                FinancialDomainException.class,
                () -> money("9999999999.99")
                        .add(money("0.01"))
        );
    }

    @Test
    void shouldRejectNegativeSubtractionResult() {

        assertThrows(
                FinancialDomainException.class,
                () -> money("10.00")
                        .subtract(money("10.01"))
        );
    }

    @Test
    void shouldRejectNullMoney() {

        assertThrows(
                FinancialDomainException.class,
                () -> Money.of(null)
        );
    }
}
