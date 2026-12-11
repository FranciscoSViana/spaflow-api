package com.spaflow.identity.adapter.in.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record LoginRequest(

        @NotBlank
        @Email
        @Size(max = 254)
        String email,

        @NotBlank
        @Size(max = 1024)
        String password,

        UUID tenantId

) {

    @Override
    public String toString() {

        return "LoginRequest["
                + "email=REDACTED"
                + ", password=REDACTED"
                + ", tenantId=" + tenantId
                + "]";
    }
}
