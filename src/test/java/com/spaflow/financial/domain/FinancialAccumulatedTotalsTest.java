package com.spaflow.financial.domain;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.financial.domain.model.FinancialTotal;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.ReceivableStatus;
import com.spaflow.financial.domain.service.ReceivableBalanceCalculator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialAccumulatedTotalsTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T12:00:00Z");

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }

    private FinancialTotal total(String value) {

        return FinancialTotal.of(
                new BigDecimal(value)
        );
    }

    @Test
    void shouldAcceptAccumulatedTotalAboveIndividualLimit() {

        var value = total("20000000000.00");

        assertThat(value.amount())
                .isEqualByComparingTo("20000000000.00");
    }

    @Test
    void shouldPreserveIndividualMoneyLimit() {

        assertThatThrownBy(
                () -> money("10000000000.00")
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldRejectNegativeAccumulatedTotal() {

        assertThatThrownBy(
                () -> total("-0.01")
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldRejectInvalidDecimalScale() {

        assertThatThrownBy(
                () -> total("100.001")
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldRejectNullAccumulatedTotal() {

        assertThatThrownBy(
                () -> new FinancialTotal(null)
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldAddPaymentWithoutIndividualLimitOverflow() {

        var result = total("9999999999.99")
                .add(money("100.00"));

        assertThat(result.amount())
                .isEqualByComparingTo("10000000099.99");
    }

    @Test
    void shouldCalculateBalanceWithLargeHistoricalTotals() {

        var balance =
                ReceivableBalanceCalculator.calculate(
                        money("180.00"),
                        Money.ZERO,
                        total("20000000100.00"),
                        total("20000000000.00"),
                        false
                );

        assertThat(balance.netPaid())
                .isEqualTo(money("100.00"));

        assertThat(balance.outstandingAmount())
                .isEqualTo(money("80.00"));

        assertThat(balance.status())
                .isEqualTo(
                        ReceivableStatus.PARTIALLY_PAID
                );
    }

    @Test
    void shouldRejectRefundsAboveHistoricalPayments() {

        assertThatThrownBy(
                () -> ReceivableBalanceCalculator.calculate(
                        money("180.00"),
                        Money.ZERO,
                        total("20000000000.00"),
                        total("20000000000.01"),
                        false
                )
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldRejectNetPaidAboveContractedAmount() {

        assertThatThrownBy(
                () -> ReceivableBalanceCalculator.calculate(
                        money("180.00"),
                        Money.ZERO,
                        total("20000000181.00"),
                        total("20000000000.00"),
                        false
                )
        ).isInstanceOf(FinancialDomainException.class);
    }

    @Test
    void shouldPreserveHistoricalBalanceAfterCancellation() {

        var receivable = FinancialReceivable.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                money("180.00"),
                NOW
        );

        var cancelled = receivable.cancel(
                FinancialTotal.ZERO,
                FinancialTotal.ZERO,
                NOW.plusSeconds(1)
        );

        var balance = cancelled.calculateBalance(
                FinancialTotal.ZERO,
                FinancialTotal.ZERO
        );

        assertThat(balance.originalAmount())
                .isEqualTo(money("180.00"));

        assertThat(balance.outstandingAmount())
                .isEqualTo(money("180.00"));

        assertThat(balance.collectibleAmount())
                .isEqualTo(Money.ZERO);

        assertThat(balance.status())
                .isEqualTo(ReceivableStatus.CANCELLED);
    }

    @Test
    void shouldCalculateCollectibleAmountForActiveReceivable() {

        var balance =
                ReceivableBalanceCalculator.calculate(
                        money("180.00"),
                        money("20.00"),
                        total("100.00"),
                        total("30.00"),
                        false
                );

        assertThat(balance.collectibleAmount())
                .isEqualTo(money("90.00"));
    }

    @Test
    void shouldReconcileLargeHistoricalTotals() {

        var receivable = FinancialReceivable.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                money("180.00"),
                NOW
        );

        var reconciled = receivable.reconcile(
                total("20000000180.00"),
                total("20000000000.00"),
                NOW.plusSeconds(1)
        );

        assertThat(reconciled.status())
                .isEqualTo(ReceivableStatus.PAID);

        assertThat(reconciled.version())
                .isEqualTo(1);
    }
}
