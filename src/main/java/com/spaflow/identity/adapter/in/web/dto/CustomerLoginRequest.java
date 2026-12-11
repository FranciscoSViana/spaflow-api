package com.spaflow.identity.adapter.in.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerLoginRequest(

        @NotBlank
        @Email
        @Size(max = 254)
        String email,

        @NotBlank
        @Size(max = 1024)
        String password

) {

    @Override
    public String toString() {

        return "CustomerLoginRequest[REDACTED]";
    }
}
