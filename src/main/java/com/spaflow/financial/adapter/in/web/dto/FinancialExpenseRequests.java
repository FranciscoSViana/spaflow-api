package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.domain.model.PaymentMethod;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

public final class FinancialExpenseRequests {

    private FinancialExpenseRequests() {
    }

    public record CategoryRequest(

            @NotBlank
            @Size(max = 120)
            String name,

            @Size(max = 500)
            String description
    ) {
    }

    public record CreateExpenseRequest(

            @NotNull
            UUID categoryId,

            @NotBlank
            @Size(max = 500)
            String description,

            @Size(max = 200)
            String supplierName,

            @Size(max = 120)
            String documentReference,

            @Size(max = 1000)
            String notes,

            @NotNull
            @DecimalMin("0.01")
            @Digits(integer = 10, fraction = 2)
            BigDecimal amount,

            @NotNull
            LocalDate competenceDate,

            @NotNull
            LocalDate dueDate
    ) {
    }

    public record RegisterExpensePaymentRequest(

            @NotNull
            @DecimalMin("0.01")
            @Digits(integer = 10, fraction = 2)
            BigDecimal amount,

            @NotNull
            PaymentMethod method,

            @Size(max = 1000)
            String notes,

            @PastOrPresent
            Instant paidAt
    ) {
    }

    public record RegisterExpenseReversalRequest(

            @NotNull
            @DecimalMin("0.01")
            @Digits(integer = 10, fraction = 2)
            BigDecimal amount,

            @NotBlank
            @Size(max = 500)
            String reason,

            @PastOrPresent
            Instant reversedAt
    ) {
    }

    public record CancelExpenseRequest(

            @NotBlank
            @Size(max = 500)
            String reason
    ) {
    }
}
