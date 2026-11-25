package com.spaflow.service.adapter.in.web.dto;

import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SpaServiceResponse(
        UUID id,
        UUID categoryId,
        String name,
        String description,
        int durationMinutes,
        BigDecimal price,
        ServiceStatus status,
        Instant createdAt,
        Instant updatedAt
) {
    public static SpaServiceResponse from(SpaService service) {
        return new SpaServiceResponse(
                service.id(),
                service.categoryId(),
                service.name(),
                service.description(),
                service.durationMinutes(),
                service.price(),
                service.status(),
                service.createdAt(),
                service.updatedAt()
        );
    }
}
