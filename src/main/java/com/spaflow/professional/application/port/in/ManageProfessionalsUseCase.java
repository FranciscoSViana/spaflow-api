package com.spaflow.professional.application.port.in;

import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalService;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface ManageProfessionalsUseCase {

    Professional create(
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            String biography
    );

    Professional get(UUID tenantId, UUID professionalId);

    Page<Professional> list(UUID tenantId, Pageable pageable);

    Professional update(
            UUID tenantId,
            UUID professionalId,
            String fullName,
            String email,
            String phone,
            String biography
    );

    Professional changeStatus(
            UUID tenantId,
            UUID professionalId,
            ProfessionalStatus status
    );

    ProfessionalService assignService(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId,
            BigDecimal customPrice,
            Integer customDurationMinutes
    );

    List<ProfessionalService> listServices(
            UUID tenantId,
            UUID professionalId
    );

    void removeService(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    );

    Professional changeVisibility(
            UUID tenantId,
            UUID professionalId,
            boolean publicVisible
    );
}
