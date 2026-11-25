package com.spaflow.customer.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyPublicCustomerRequest(

        @NotBlank(message = "Código de verificação obrigatório.")
        @Pattern(
                regexp = "^[0-9]{6}$",
                message = "Código deve possuir seis dígitos."
        )
        String code

) {

    @Override
    public String toString() {
        return "VerifyPublicCustomerRequest[REDACTED]";
    }
}
