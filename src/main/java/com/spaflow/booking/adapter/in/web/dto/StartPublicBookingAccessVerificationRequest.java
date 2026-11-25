package com.spaflow.booking.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StartPublicBookingAccessVerificationRequest(

        @NotBlank(message = "Contato obrigatório.")
        @Size(max = 254, message = "Contato inválido.")
        String contact

) {

    @Override
    public String toString() {

        return "StartPublicBookingAccessVerificationRequest[" +
                "contact=REDACTED]";
    }
}
