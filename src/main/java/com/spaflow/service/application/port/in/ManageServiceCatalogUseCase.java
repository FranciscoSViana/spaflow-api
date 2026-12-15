package com.spaflow.service.application.port.in;

import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface ManageServiceCatalogUseCase {

    ServiceCategory createCategory(
            UUID tenantId,
            String name,
            String description
    );

    List<ServiceCategory> listCategories(UUID tenantId);

    ServiceCategory getCategory(
            UUID tenantId,
            UUID categoryId
    );

    ServiceCategory updateCategory(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description
    );

    ServiceCategory changeCategoryStatus(
            UUID tenantId,
            UUID categoryId,
            boolean active
    );

    SpaService createService(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            Integer bufferBeforeMinutes,
            Integer bufferAfterMinutes,
            BigDecimal price
    );

    SpaService getService(
            UUID tenantId,
            UUID serviceId
    );

    Page<SpaService> listServices(
            UUID tenantId,
            String search,
            UUID categoryId,
            ServiceStatus status,
            Pageable pageable
    );

    SpaService updateService(
            UUID tenantId,
            UUID serviceId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            Integer bufferBeforeMinutes,
            Integer bufferAfterMinutes,
            BigDecimal price
    );

    SpaService changeStatus(
            UUID tenantId,
            UUID serviceId,
            ServiceStatus status
    );

    SpaService changeVisibility(
            UUID tenantId,
            UUID serviceId,
            boolean publicVisible
    );
}
