package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.domain.model.Tenant;

import java.util.List;

public record TenantPageResponse(
        List<TenantResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static TenantPageResponse from(TenantPage<Tenant> result) {

        return new TenantPageResponse(
                result.content()
                        .stream()
                        .map(TenantResponse::from)
                        .toList(),
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }
}
