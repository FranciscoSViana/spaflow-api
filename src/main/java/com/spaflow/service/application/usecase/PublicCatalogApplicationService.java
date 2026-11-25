package com.spaflow.service.application.usecase;

import com.spaflow.service.application.port.out.PublicCatalogQueryPort;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort.PublicProfessional;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort.PublicService;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PublicCatalogApplicationService {

    private final FindPublicTenantUseCase tenantUseCase;
    private final PublicCatalogQueryPort catalogQuery;

    public PublicCatalogApplicationService(
            FindPublicTenantUseCase tenantUseCase,
            PublicCatalogQueryPort catalogQuery
    ) {
        this.tenantUseCase = tenantUseCase;
        this.catalogQuery = catalogQuery;
    }

    @Transactional(readOnly = true)
    public List<PublicService> listServices(String slug) {
        UUID tenantId = tenantUseCase.execute(slug).id();
        return catalogQuery.findServices(tenantId);
    }

    @Transactional(readOnly = true)
    public List<PublicProfessional> listProfessionals(
            String slug,
            UUID serviceId
    ) {
        UUID tenantId = tenantUseCase.execute(slug).id();

        return catalogQuery.findProfessionals(
                tenantId,
                serviceId
        );
    }
}
