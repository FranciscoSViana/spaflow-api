package com.spaflow.service.adapter.in.web.dto;

import jakarta.validation.constraints.NotNull;

public record ServiceCategoryStatusRequest(

        @NotNull(message = "O status da categoria é obrigatório.")
        Boolean active

) {
}
