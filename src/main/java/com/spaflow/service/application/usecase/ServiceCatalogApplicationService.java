package com.spaflow.service.application.usecase;

import com.spaflow.service.application.exception.*;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.application.port.out.*;
import com.spaflow.service.domain.model.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class ServiceCatalogApplicationService
        implements ManageServiceCatalogUseCase {

    private final ServiceCategoryRepositoryPort categories;
    private final SpaServiceRepositoryPort services;

    public ServiceCatalogApplicationService(
            ServiceCategoryRepositoryPort categories,
            SpaServiceRepositoryPort services
    ) {
        this.categories = categories;
        this.services = services;
    }

    @Override
    @Transactional
    public ServiceCategory createCategory(
            UUID tenantId,
            String name,
            String description
    ) {
        ServiceCategory category = ServiceCategory.create(
                tenantId, name, description
        );

        if (categories.existsByTenantIdAndNameIgnoreCase(
                tenantId, category.name()
        )) {
            throw new ServiceAlreadyExistsException(
                    "Já existe uma categoria com esse nome."
            );
        }

        return categories.save(category);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ServiceCategory> listCategories(UUID tenantId) {
        return categories.findAllByTenantId(tenantId);
    }

    @Override
    @Transactional
    public SpaService createService(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            BigDecimal price
    ) {
        requireActiveCategory(tenantId, categoryId);

        SpaService service = SpaService.create(
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                price
        );

        if (services.existsByTenantIdAndNameIgnoreCase(
                tenantId, service.name()
        )) {
            throw new ServiceAlreadyExistsException(
                    "Já existe um serviço com esse nome."
            );
        }

        return services.save(service);
    }

    @Override
    @Transactional(readOnly = true)
    public SpaService getService(
            UUID tenantId,
            UUID serviceId
    ) {
        return services.findByIdAndTenantId(serviceId, tenantId)
                .orElseThrow(ServiceNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<SpaService> listServices(
            UUID tenantId,
            String search,
            UUID categoryId,
            ServiceStatus status,
            Pageable pageable
    ) {
        return services.search(
                tenantId,
                search == null ? "" : search.trim(),
                categoryId,
                status,
                pageable
        );
    }

    @Override
    @Transactional
    public SpaService updateService(
            UUID tenantId,
            UUID serviceId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            BigDecimal price
    ) {
        SpaService current = getService(tenantId, serviceId);

        requireActiveCategory(tenantId, categoryId);

        SpaService updated = current.update(
                categoryId,
                name,
                description,
                durationMinutes,
                price
        );

        if (services.existsByTenantIdAndNameIgnoreCaseAndIdNot(
                tenantId, updated.name(), serviceId
        )) {
            throw new ServiceAlreadyExistsException(
                    "Já existe outro serviço com esse nome."
            );
        }

        return services.save(updated);
    }

    @Override
    @Transactional
    public SpaService changeStatus(
            UUID tenantId,
            UUID serviceId,
            ServiceStatus status
    ) {
        SpaService current = getService(tenantId, serviceId);

        if (status == null) {
            throw new com.spaflow.service.domain.exception
                    .ServiceDomainException(
                    "O status é obrigatório."
            );
        }

        return services.save(current.changeStatus(status));
    }

    private void requireActiveCategory(
            UUID tenantId,
            UUID categoryId
    ) {
        ServiceCategory category = categories
                .findByIdAndTenantId(categoryId, tenantId)
                .filter(ServiceCategory::active)
                .orElseThrow(ServiceCategoryNotFoundException::new);
    }
}
