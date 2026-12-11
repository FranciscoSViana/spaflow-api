package com.spaflow.identity.adapter.in.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerEmailRequest(

        @NotBlank
        @Email
        @Size(max = 254)
        String email

) {

    @Override
    public String toString() {

        return "CustomerEmailRequest[REDACTED]";
    }
}
