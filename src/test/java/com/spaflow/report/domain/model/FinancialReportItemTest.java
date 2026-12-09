package com.spaflow.report.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FinancialReportItemTest {

    @ParameterizedTest
    @EnumSource(FinancialMovementType.class)
    void shouldApplyCorrectCashFlowSign(
            FinancialMovementType type
    ) {

        var amount = new BigDecimal("100.00");

        var item = FinancialReportItem.of(
                UUID.randomUUID(),
                type,
                UUID.randomUUID(),
                null,
                Instant.now(),
                "PIX",
                amount
        );

        assertThat(item.amount())
                .isEqualByComparingTo("100.00");

        assertThat(item.signedAmount())
                .isEqualByComparingTo(
                        type.isInflow()
                                ? "100.00"
                                : "-100.00"
                );

        assertThat(item.currency()).isEqualTo("BRL");
    }

    @Test
    void shouldRejectZeroAmount() {

        assertThatThrownBy(
                () -> FinancialReportItem.of(
                        UUID.randomUUID(),
                        FinancialMovementType.CUSTOMER_PAYMENT,
                        UUID.randomUUID(),
                        null,
                        Instant.now(),
                        "PIX",
                        BigDecimal.ZERO
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNegativeOriginalAmount() {

        assertThatThrownBy(
                () -> FinancialReportItem.of(
                        UUID.randomUUID(),
                        FinancialMovementType.CUSTOMER_REFUND,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Instant.now(),
                        "PIX",
                        new BigDecimal("-10.00")
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
