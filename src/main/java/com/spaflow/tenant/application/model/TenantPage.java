package com.spaflow.tenant.application.model;

import java.util.List;

public record TenantPage<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public TenantPage {
        content = List.copyOf(content);
    }
}
