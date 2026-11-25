package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.professional.domain.model.ProfessionalService;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "professional_services")
public class ProfessionalServiceJpaEntity {

    @EmbeddedId
    private ProfessionalServiceId id;

    @Column(name = "custom_price", precision = 12, scale = 2)
    private BigDecimal customPrice;

    @Column(name = "custom_duration_minutes")
    private Integer customDurationMinutes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProfessionalServiceJpaEntity() {
    }

    public ProfessionalServiceJpaEntity(ProfessionalService association) {
        id = new ProfessionalServiceId(
                association.tenantId(),
                association.professionalId(),
                association.serviceId()
        );
        customPrice = association.customPrice();
        customDurationMinutes = association.customDurationMinutes();
        createdAt = association.createdAt();
    }

    public ProfessionalService toDomain() {
        return new ProfessionalService(
                id.tenantId(),
                id.professionalId(),
                id.serviceId(),
                customPrice,
                customDurationMinutes,
                createdAt
        );
    }
}
