package com.spaflow.service.adapter.in.web.dto;

import com.spaflow.service.domain.model.ServiceCategory;

import java.time.Instant;
import java.util.UUID;

public record ServiceCategoryResponse(
        UUID id,
        String name,
        String description,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
    public static ServiceCategoryResponse from(
            ServiceCategory category
    ) {
        return new ServiceCategoryResponse(
                category.id(),
                category.name(),
                category.description(),
                category.active(),
                category.createdAt(),
                category.updatedAt()
        );
    }
}
