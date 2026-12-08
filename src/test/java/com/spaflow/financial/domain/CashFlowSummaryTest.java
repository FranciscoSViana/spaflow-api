package com.spaflow.financial.domain;

import com.spaflow.financial.domain.model.CashFlowSummary;
import com.spaflow.financial.domain.model.FinancialTotal;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CashFlowSummaryTest {

    private static final Instant FROM =
            Instant.parse("2026-12-01T00:00:00Z");

    private static final Instant TO =
            Instant.parse("2027-01-01T00:00:00Z");

    @Test
    void shouldCalculateTotalInflows() {

        CashFlowSummary summary = summary(
                "15000.00",
                "500.00",
                "6000.00",
                "300.00"
        );

        assertEquals(
                new BigDecimal("15300.00"),
                summary.totalInflows()
        );
    }

    @Test
    void shouldCalculateTotalOutflows() {

        CashFlowSummary summary = summary(
                "15000.00",
                "500.00",
                "6000.00",
                "300.00"
        );

        assertEquals(
                new BigDecimal("6500.00"),
                summary.totalOutflows()
        );
    }

    @Test
    void shouldCalculatePositiveNetCashFlow() {

        CashFlowSummary summary = summary(
                "15000.00",
                "500.00",
                "6000.00",
                "300.00"
        );

        assertEquals(
                new BigDecimal("8800.00"),
                summary.netCashFlow()
        );
    }

    @Test
    void shouldAllowNegativeNetCashFlow() {

        CashFlowSummary summary = summary(
                "100.00",
                "20.00",
                "300.00",
                "10.00"
        );

        assertEquals(
                new BigDecimal("-210.00"),
                summary.netCashFlow()
        );
    }

    @Test
    void shouldReturnZeroForEmptyPeriod() {

        CashFlowSummary summary = summary(
                "0.00",
                "0.00",
                "0.00",
                "0.00"
        );

        assertEquals(
                new BigDecimal("0.00"),
                summary.netCashFlow()
        );
    }

    @Test
    void shouldSupportAccumulatedValuesAboveMoneyLimit() {

        CashFlowSummary summary = summary(
                "20000000000.00",
                "10000000000.00",
                "5000000000.00",
                "1000000000.00"
        );

        assertEquals(
                new BigDecimal("6000000000.00"),
                summary.netCashFlow()
        );
    }

    @Test
    void shouldRejectInvalidPeriod() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new CashFlowSummary(
                        TO,
                        FROM,
                        total("0.00"),
                        total("0.00"),
                        total("0.00"),
                        total("0.00")
                )
        );
    }

    @Test
    void shouldReturnBrazilianCurrency() {

        CashFlowSummary summary = summary(
                "0.00",
                "0.00",
                "0.00",
                "0.00"
        );

        assertEquals(
                "BRL",
                summary.currency()
        );
    }

    private CashFlowSummary summary(
            String customerPayments,
            String customerRefunds,
            String expensePayments,
            String expenseReversals
    ) {

        return new CashFlowSummary(
                FROM,
                TO,
                total(customerPayments),
                total(customerRefunds),
                total(expensePayments),
                total(expenseReversals)
        );
    }

    private FinancialTotal total(String amount) {

        return FinancialTotal.of(
                new BigDecimal(amount)
        );
    }
}
