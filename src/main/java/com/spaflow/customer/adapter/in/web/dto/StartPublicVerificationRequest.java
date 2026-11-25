package com.spaflow.customer.adapter.in.web.dto;

import com.spaflow.customer.domain.model.VerificationChannel;
import jakarta.validation.constraints.*;

public record StartPublicVerificationRequest(

        @NotBlank(message = "Nome obrigatório.")
        @Size(
                max = 150,
                message = "Nome deve possuir até 150 caracteres."
        )
        String fullName,

        @NotBlank(message = "E-mail obrigatório.")
        @Email(message = "E-mail inválido.")
        @Size(
                max = 254,
                message = "E-mail deve possuir até 254 caracteres."
        )
        String email,

        @NotBlank(message = "Telefone obrigatório.")
        @Pattern(
                regexp = "^\\+[1-9][0-9]{7,14}$",
                message = "Telefone deve estar no formato E.164."
        )
        String phone,

        @NotNull(message = "Canal de verificação obrigatório.")
        VerificationChannel channel

) {

    @Override
    public String toString() {
        return "StartPublicVerificationRequest[REDACTED]";
    }
}
