package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.domain.model.PaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public final class FinancialRequests {

    private FinancialRequests() {
    }

    public record CreateReceivableRequest(

            @NotNull
            UUID appointmentId

    ) {
    }

    public record ApplyDiscountRequest(

            @NotNull
            @DecimalMin("0.00")
            @Digits(integer = 10, fraction = 2)
            BigDecimal discount,

            @NotBlank
            @Size(max = 500)
            String reason

    ) {
    }

    public record RegisterPaymentRequest(

            @NotNull
            @DecimalMin("0.01")
            @Digits(integer = 10, fraction = 2)
            BigDecimal amount,

            @NotNull
            PaymentMethod method,

            @Size(max = 1000)
            String notes,

            @PastOrPresent
            Instant receivedAt

    ) {
    }

    public record RegisterRefundRequest(

            @NotNull
            @DecimalMin("0.01")
            @Digits(integer = 10, fraction = 2)
            BigDecimal amount,

            @NotBlank
            @Size(max = 500)
            String reason,

            @PastOrPresent
            Instant refundedAt

    ) {
    }
}
