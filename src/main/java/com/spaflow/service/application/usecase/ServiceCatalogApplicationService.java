package com.spaflow.service.application.usecase;

import com.spaflow.service.application.exception.ServiceAlreadyExistsException;
import com.spaflow.service.application.exception.ServiceCategoryNotFoundException;
import com.spaflow.service.application.exception.ServiceNotFoundException;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.application.port.out.ServiceCategoryRepositoryPort;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.exception.ServiceDomainException;
import com.spaflow.service.domain.model.ServiceCategory;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class ServiceCatalogApplicationService implements ManageServiceCatalogUseCase {

    private static final int DEFAULT_BUFFER_MINUTES = 0;

    private final ServiceCategoryRepositoryPort categories;
    private final SpaServiceRepositoryPort services;
    private final ScheduleLockPort scheduleLock;

    public ServiceCatalogApplicationService(
            ServiceCategoryRepositoryPort categories,
            SpaServiceRepositoryPort services,
            ScheduleLockPort scheduleLock
    ) {

        this.categories = categories;
        this.services = services;
        this.scheduleLock = scheduleLock;
    }

    @Override
    @Transactional
    public ServiceCategory createCategory(
            UUID tenantId,
            String name,
            String description
    ) {

        scheduleLock.acquire(tenantId);

        ServiceCategory category = ServiceCategory.create(
                tenantId,
                name,
                description
        );

        if (categories.existsByTenantIdAndNameIgnoreCase(
                tenantId,
                category.name()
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
    @Transactional(readOnly = true)
    public ServiceCategory getCategory(
            UUID tenantId,
            UUID categoryId
    ) {

        return categories.findByIdAndTenantId(
                categoryId,
                tenantId
        ).orElseThrow(
                ServiceCategoryNotFoundException::new
        );
    }

    @Override
    @Transactional
    public ServiceCategory updateCategory(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description
    ) {

        scheduleLock.acquire(tenantId);

        ServiceCategory current = getCategory(
                tenantId,
                categoryId
        );

        ServiceCategory updated = current.update(
                name,
                description
        );

        if (current == updated) {
            return current;
        }

        if (categories
                .existsByTenantIdAndNameIgnoreCaseAndIdNot(
                        tenantId,
                        updated.name(),
                        categoryId
                )) {

            throw new ServiceAlreadyExistsException(
                    "Já existe outra categoria com esse nome."
            );
        }

        return categories.save(updated);
    }

    @Override
    @Transactional
    public ServiceCategory changeCategoryStatus(
            UUID tenantId,
            UUID categoryId,
            boolean active
    ) {

        scheduleLock.acquire(tenantId);

        ServiceCategory current = getCategory(
                tenantId,
                categoryId
        );

        if (current.active() == active) {
            return current;
        }

        if (!active) {

            boolean hasActiveServices = services.search(
                    tenantId,
                    "",
                    categoryId,
                    ServiceStatus.ACTIVE,
                    PageRequest.of(0, 1)
            ).hasContent();

            if (hasActiveServices) {

                throw new ServiceDomainException(
                        "Não é possível desativar uma categoria "
                                + "que possui serviços ativos."
                );
            }
        }

        return categories.save(
                current.changeStatus(active)
        );
    }

    @Override
    @Transactional
    public SpaService createService(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description,
            int durationMinutes,
            Integer bufferBeforeMinutes,
            Integer bufferAfterMinutes,
            BigDecimal price
    ) {

        scheduleLock.acquire(tenantId);

        requireActiveCategory(tenantId, categoryId);

        int resolvedBufferBefore = resolveBuffer(
                bufferBeforeMinutes,
                DEFAULT_BUFFER_MINUTES
        );

        int resolvedBufferAfter = resolveBuffer(
                bufferAfterMinutes,
                DEFAULT_BUFFER_MINUTES
        );

        SpaService service = SpaService.create(
                tenantId,
                categoryId,
                name,
                description,
                durationMinutes,
                resolvedBufferBefore,
                resolvedBufferAfter,
                price
        );

        if (services.existsByTenantIdAndNameIgnoreCase(
                tenantId,
                service.name()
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

        return services.findByIdAndTenantId(
                serviceId,
                tenantId
        ).orElseThrow(
                ServiceNotFoundException::new
        );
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
            Integer bufferBeforeMinutes,
            Integer bufferAfterMinutes,
            BigDecimal price
    ) {

        scheduleLock.acquire(tenantId);

        SpaService current = getService(
                tenantId,
                serviceId
        );

        requireActiveCategory(tenantId, categoryId);

        int resolvedBufferBefore = resolveBuffer(
                bufferBeforeMinutes,
                current.bufferBeforeMinutes()
        );

        int resolvedBufferAfter = resolveBuffer(
                bufferAfterMinutes,
                current.bufferAfterMinutes()
        );

        SpaService updated = current.update(
                categoryId,
                name,
                description,
                durationMinutes,
                resolvedBufferBefore,
                resolvedBufferAfter,
                price
        );

        if (services.existsByTenantIdAndNameIgnoreCaseAndIdNot(
                tenantId,
                updated.name(),
                serviceId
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

        scheduleLock.acquire(tenantId);

        SpaService current = getService(
                tenantId,
                serviceId
        );

        if (status == null) {

            throw new ServiceDomainException(
                    "O status é obrigatório."
            );
        }

        if (status == ServiceStatus.ACTIVE) {

            requireActiveCategory(
                    tenantId,
                    current.categoryId()
            );
        }

        return services.save(
                current.changeStatus(status)
        );
    }

    @Override
    @Transactional
    public SpaService changeVisibility(
            UUID tenantId,
            UUID serviceId,
            boolean publicVisible
    ) {

        scheduleLock.acquire(tenantId);

        SpaService current = getService(
                tenantId,
                serviceId
        );

        if (current.publicVisible() == publicVisible) {
            return current;
        }

        SpaService updated = current.changeVisibility(
                publicVisible
        );

        return services.save(updated);
    }

    private void requireActiveCategory(
            UUID tenantId,
            UUID categoryId
    ) {

        categories.findByIdAndTenantId(
                        categoryId,
                        tenantId
                )
                .filter(ServiceCategory::active)
                .orElseThrow(
                        ServiceCategoryNotFoundException::new
                );
    }

    private int resolveBuffer(
            Integer requestedValue,
            int fallbackValue
    ) {

        return requestedValue == null
                ? fallbackValue
                : requestedValue;
    }
}
