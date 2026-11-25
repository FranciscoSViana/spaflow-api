package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyPublicBookingAccessRequest(

        @NotBlank(message = "Código obrigatório.")
        @Pattern(
                regexp = "^[0-9]{6}$",
                message = "Código inválido."
        )
        String code

) {

    @Override
    public String toString() {

        return "VerifyPublicBookingAccessRequest[" +
                "code=REDACTED]";
    }
}
