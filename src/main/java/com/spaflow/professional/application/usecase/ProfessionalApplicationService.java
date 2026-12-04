package com.spaflow.professional.application.usecase;

import com.spaflow.professional.application.exception.ProfessionalNotFoundException;
import com.spaflow.professional.application.port.in.ManageProfessionalsUseCase;
import com.spaflow.professional.application.port.out.ProfessionalRepositoryPort;
import com.spaflow.professional.application.port.out.ProfessionalServiceRepositoryPort;
import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalService;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.out.SpaServiceRepositoryPort;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class ProfessionalApplicationService implements ManageProfessionalsUseCase {

    private final ProfessionalRepositoryPort professionals;
    private final ProfessionalServiceRepositoryPort associations;
    private final SpaServiceRepositoryPort services;
    private final ScheduleLockPort scheduleLock;

    public ProfessionalApplicationService(
            ProfessionalRepositoryPort professionals,
            ProfessionalServiceRepositoryPort associations,
            SpaServiceRepositoryPort services, ScheduleLockPort scheduleLock
    ) {
        this.professionals = professionals;
        this.associations = associations;
        this.services = services;
        this.scheduleLock = scheduleLock;
    }

    @Override
    @Transactional
    public Professional create(
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            String biography
    ) {
        return professionals.save(
                Professional.create(
                        tenantId, fullName, email, phone, biography
                )
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Professional get(UUID tenantId, UUID professionalId) {
        return professionals
                .findByIdAndTenantId(professionalId, tenantId)
                .orElseThrow(ProfessionalNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Professional> list(
            UUID tenantId, Pageable pageable
    ) {
        return professionals.findAllByTenantId(tenantId, pageable);
    }

    @Override
    @Transactional
    public Professional update(
            UUID tenantId,
            UUID professionalId,
            String fullName,
            String email,
            String phone,
            String biography
    ) {

        scheduleLock.acquire(tenantId);

        Professional current = get(
                tenantId,
                professionalId
        );

        return professionals.save(
                current.update(
                        fullName,
                        email,
                        phone,
                        biography
                )
        );
    }

    @Override
    @Transactional
    public Professional changeStatus(
            UUID tenantId,
            UUID professionalId,
            ProfessionalStatus status
    ) {

        if (status == null) {
            throw new ProfessionalDomainException(
                    "O status é obrigatório."
            );
        }

        scheduleLock.acquire(tenantId);

        Professional current = get(
                tenantId,
                professionalId
        );

        return professionals.save(
                current.changeStatus(status)
        );
    }

    @Override
    @Transactional
    public ProfessionalService assignService(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId,
            BigDecimal customPrice,
            Integer customDurationMinutes
    ) {
        scheduleLock.acquire(tenantId);

        Professional professional = get(tenantId, professionalId);

        if (!professional.canReceiveAppointments()) {
            throw new ProfessionalDomainException(
                    "Profissional inativo não pode receber novos serviços."
            );
        }

        var service = services
                .findByIdAndTenantId(serviceId, tenantId)
                .orElseThrow(() -> new ProfessionalDomainException(
                        "Serviço não encontrado neste estabelecimento."
                ));

        if (service.status() != ServiceStatus.ACTIVE) {
            throw new ProfessionalDomainException(
                    "Não é possível associar um serviço inativo."
            );
        }

        if (associations.exists(
                tenantId, professionalId, serviceId
        )) {
            throw new ProfessionalDomainException(
                    "O profissional já executa esse serviço."
            );
        }

        ProfessionalService association = ProfessionalService.create(
                tenantId,
                professionalId,
                serviceId,
                customPrice,
                customDurationMinutes
        );

        return associations.save(association);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProfessionalService> listServices(
            UUID tenantId,
            UUID professionalId
    ) {
        get(tenantId, professionalId);

        return associations.findAllByTenantIdAndProfessionalId(
                tenantId, professionalId
        );
    }

    @Override
    @Transactional
    public void removeService(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {
        scheduleLock.acquire(tenantId);

        get(tenantId, professionalId);

        if (!associations.exists(
                tenantId, professionalId, serviceId
        )) {
            throw new ProfessionalDomainException(
                    "O serviço não está associado ao profissional."
            );
        }

        associations.delete(
                tenantId, professionalId, serviceId
        );
    }

    @Override
    @Transactional
    public Professional changeVisibility(
            UUID tenantId,
            UUID professionalId,
            boolean publicVisible
    ) {

        scheduleLock.acquire(tenantId);

        Professional current = get(
                tenantId,
                professionalId
        );

        if (current.publicVisible() == publicVisible) {
            return current;
        }

        Professional updated = current.changeVisibility(
                publicVisible
        );

        return professionals.save(updated);
    }
}
