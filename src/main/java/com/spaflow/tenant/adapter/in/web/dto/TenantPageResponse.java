package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.application.model.TenantPage;
import com.spaflow.tenant.domain.model.Tenant;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;

public record TenantPageResponse(
        List<TenantResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages
) {

    public static TenantPageResponse from(TenantPage<Tenant> result, Map<UUID, String> numbers) {

        return new TenantPageResponse(
                result.content()
                        .stream()
                        .map(tenant -> TenantResponse.from(tenant,
                                BusinessRecordNumberQueryPort.requireNumber(numbers, tenant.getId())))
                        .toList(),
                result.page(),
                result.size(),
                result.totalElements(),
                result.totalPages()
        );
    }
}
