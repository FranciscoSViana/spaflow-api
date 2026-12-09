package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.DashboardGranularity;
import com.spaflow.dashboard.domain.model.FinancialTrend;
import com.spaflow.financial.domain.model.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record FinancialTrendResponse(

        LocalDate from,

        LocalDate to,

        DashboardGranularity granularity,

        String timezone,

        Instant generatedAt,

        String currency,

        String accountingBasis,

        List<PointResponse> points

) {

    public static FinancialTrendResponse from(
            FinancialTrend trend
    ) {

        return new FinancialTrendResponse(

                trend.period().from(),

                trend.period().to(),

                trend.granularity(),

                trend.timezone().getId(),

                trend.generatedAt(),

                Money.CURRENCY,

                "CASH",

                trend.points()
                        .stream()
                        .map(PointResponse::from)
                        .toList()
        );
    }

    public record PointResponse(

            LocalDate from,

            LocalDate to,

            BigDecimal grossReceipts,

            BigDecimal customerRefunds,

            BigDecimal netReceipts,

            BigDecimal paidExpenses,

            BigDecimal expenseReversals,

            BigDecimal netExpenses,

            BigDecimal totalInflows,

            BigDecimal totalOutflows,

            BigDecimal netCashFlow

    ) {

        public static PointResponse from(
                FinancialTrend.Point point
        ) {

            var cashFlow = point.cashFlow();

            var grossReceipts =
                    cashFlow.customerPayments().amount();

            var customerRefunds =
                    cashFlow.customerRefunds().amount();

            var paidExpenses =
                    cashFlow.expensePayments().amount();

            var expenseReversals =
                    cashFlow.expenseReversals().amount();

            return new PointResponse(

                    point.from(),

                    point.to(),

                    grossReceipts,

                    customerRefunds,

                    grossReceipts.subtract(
                            customerRefunds
                    ),

                    paidExpenses,

                    expenseReversals,

                    paidExpenses.subtract(
                            expenseReversals
                    ),

                    cashFlow.totalInflows(),

                    cashFlow.totalOutflows(),

                    cashFlow.netCashFlow()
            );
        }
    }
}
