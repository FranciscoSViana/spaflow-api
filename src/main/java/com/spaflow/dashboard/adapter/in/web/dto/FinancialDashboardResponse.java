package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.FinancialDashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record FinancialDashboardResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        String currency,

        String accountingBasis,

        FinancialIndicators financial

) {

    public static FinancialDashboardResponse from(
            FinancialDashboard dashboard
    ) {

        return new FinancialDashboardResponse(

                dashboard.period().from(),

                dashboard.period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                dashboard.currency(),

                "CASH",

                FinancialIndicators.from(dashboard)
        );
    }

    public record FinancialIndicators(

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

        public static FinancialIndicators from(
                FinancialDashboard dashboard
        ) {

            return new FinancialIndicators(

                    dashboard.grossReceipts(),

                    dashboard.customerRefunds(),

                    dashboard.netReceipts(),

                    dashboard.paidExpenses(),

                    dashboard.expenseReversals(),

                    dashboard.netExpenses(),

                    dashboard.totalInflows(),

                    dashboard.totalOutflows(),

                    dashboard.netCashFlow()
            );
        }
    }
}
