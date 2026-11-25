package com.spaflow.customer.adapter.in.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CustomerRequest(

        @NotBlank(message = "Nome obrigatório.")
        @Size(max = 150)
        String fullName,

        @NotBlank(message = "Telefone obrigatório.")
        @Size(max = 20)
        String phone,

        @Email(message = "E-mail inválido.")
        @Size(max = 254)
        String email,

        @Size(max = 5000)
        String notes

) {
}
