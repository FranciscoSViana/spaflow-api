package com.spaflow.identity.adapter.in.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerVerifyEmailRequest(

        @NotBlank
        @Pattern(regexp = "[A-Za-z0-9_-]{43}")
        String token,

        @NotBlank
        @Size(min = 12, max = 72)
        String password

) {

    @Override
    public String toString() {

        return "CustomerVerifyEmailRequest[REDACTED]";
    }
}
