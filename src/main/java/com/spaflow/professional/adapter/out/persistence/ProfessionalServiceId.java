package com.spaflow.professional.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class ProfessionalServiceId implements Serializable {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "professional_id", nullable = false)
    private UUID professionalId;

    @Column(name = "service_id", nullable = false)
    private UUID serviceId;

    protected ProfessionalServiceId() {
    }

    public ProfessionalServiceId(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    ) {
        this.tenantId = Objects.requireNonNull(tenantId);
        this.professionalId = Objects.requireNonNull(professionalId);
        this.serviceId = Objects.requireNonNull(serviceId);
    }

    public UUID tenantId() {
        return tenantId;
    }

    public UUID professionalId() {
        return professionalId;
    }

    public UUID serviceId() {
        return serviceId;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }

        if (!(other instanceof ProfessionalServiceId that)) {
            return false;
        }

        return tenantId.equals(that.tenantId)
                && professionalId.equals(that.professionalId)
                && serviceId.equals(that.serviceId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(tenantId, professionalId, serviceId);
    }
}
