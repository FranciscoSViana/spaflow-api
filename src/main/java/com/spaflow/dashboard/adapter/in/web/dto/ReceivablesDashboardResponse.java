package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.ReceivablesDashboard;
import com.spaflow.financial.domain.model.Money;

import java.math.BigDecimal;
import java.time.Instant;

public record ReceivablesDashboardResponse(

        Instant generatedAt,

        String currency,

        String balanceBasis,

        long totalCount,

        long openCount,

        long partiallyPaidCount,

        long paidCount,

        long cancelledCount,

        long outstandingCount,

        BigDecimal originalAmount,

        BigDecimal discountAmount,

        BigDecimal netContractedAmount,

        BigDecimal grossPaidAmount,

        BigDecimal refundedAmount,

        BigDecimal netPaidAmount,

        BigDecimal outstandingAmount

) {

    public static ReceivablesDashboardResponse from(
            ReceivablesDashboard dashboard
    ) {

        return new ReceivablesDashboardResponse(

                dashboard.generatedAt(),

                Money.CURRENCY,

                "CURRENT_NON_CANCELLED_RECEIVABLES",

                dashboard.totalCount(),

                dashboard.openCount(),

                dashboard.partiallyPaidCount(),

                dashboard.paidCount(),

                dashboard.cancelledCount(),

                dashboard.outstandingCount(),

                dashboard.originalAmount(),

                dashboard.discountAmount(),

                dashboard.netContractedAmount(),

                dashboard.grossPaidAmount(),

                dashboard.refundedAmount(),

                dashboard.netPaidAmount(),

                dashboard.outstandingAmount()
        );
    }
}
