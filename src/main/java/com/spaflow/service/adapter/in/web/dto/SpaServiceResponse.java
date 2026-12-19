package com.spaflow.service.adapter.in.web.dto;

import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record SpaServiceResponse(
        UUID id,
        String recordNumber,
        UUID categoryId,
        String name,
        String description,
        int durationMinutes,
        int bufferBeforeMinutes,
        int bufferAfterMinutes,
        BigDecimal price,
        ServiceStatus status,
        boolean publicVisible,
        Instant createdAt,
        Instant updatedAt
) {

    public static SpaServiceResponse from(
            SpaService service, String recordNumber
    ) {
        return new SpaServiceResponse(
                service.id(),
                recordNumber,
                service.categoryId(),
                service.name(),
                service.description(),
                service.durationMinutes(),
                service.bufferBeforeMinutes(),
                service.bufferAfterMinutes(),
                service.price(),
                service.status(),
                service.publicVisible(),
                service.createdAt(),
                service.updatedAt()
        );
    }
}
