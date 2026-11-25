package com.spaflow.service.adapter.in.web.dto;

import com.spaflow.service.domain.model.ServiceStatus;
import jakarta.validation.constraints.NotNull;

public record ServiceStatusRequest(
        @NotNull ServiceStatus status
) {
}