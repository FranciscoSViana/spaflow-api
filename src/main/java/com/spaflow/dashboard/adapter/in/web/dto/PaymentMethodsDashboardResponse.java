package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.PaymentMethodsDashboard;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record PaymentMethodsDashboardResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        String currency,

        BigDecimal grossReceipts,

        BigDecimal refunds,

        BigDecimal netReceipts,

        List<MethodResponse> methods

) {

    public static PaymentMethodsDashboardResponse from(
            PaymentMethodsDashboard dashboard
    ) {

        return new PaymentMethodsDashboardResponse(

                dashboard.period().from(),

                dashboard.period().to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                Money.CURRENCY,

                dashboard.grossReceipts(),

                dashboard.refunds(),

                dashboard.netReceipts(),

                dashboard.methods()
                        .stream()
                        .map(item -> new MethodResponse(

                                item.method(),

                                item.paymentCount(),

                                item.refundCount(),

                                item.grossReceipts(),

                                item.refunds(),

                                item.netReceipts(),

                                item.averagePaymentAmount(),

                                dashboard.share(item)
                        ))
                        .toList()
        );
    }

    public record MethodResponse(

            PaymentMethod method,

            long paymentCount,

            long refundCount,

            BigDecimal grossReceipts,

            BigDecimal refunds,

            BigDecimal netReceipts,

            BigDecimal averagePaymentAmount,

            BigDecimal grossReceiptShare

    ) {
    }
}
