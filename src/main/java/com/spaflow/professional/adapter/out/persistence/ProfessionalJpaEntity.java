package com.spaflow.professional.adapter.out.persistence;

import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "professionals")
public class ProfessionalJpaEntity {

    @Id
    private UUID id;

    @Column(
            name = "tenant_id",
            nullable = false,
            updatable = false
    )
    private UUID tenantId;

    @Column(
            name = "full_name",
            nullable = false,
            length = 150
    )
    private String fullName;

    @Column(length = 254)
    private String email;

    @Column(length = 30)
    private String phone;

    @Column(columnDefinition = "text")
    private String biography;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProfessionalStatus status;

    @Column(name = "public_visible", nullable = false)
    private boolean publicVisible;

    @Column(
            name = "created_at",
            nullable = false,
            updatable = false
    )
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ProfessionalJpaEntity() {
    }

    public ProfessionalJpaEntity(
            Professional professional
    ) {
        id = professional.id();
        tenantId = professional.tenantId();
        createdAt = professional.createdAt();

        update(professional);
    }

    public void update(Professional professional) {

        if (!id.equals(professional.id())
                || !tenantId.equals(
                professional.tenantId()
        )) {

            throw new IllegalArgumentException(
                    "Não é permitido alterar a identidade do profissional."
            );
        }

        fullName = professional.fullName();
        email = professional.email();
        phone = professional.phone();
        biography = professional.biography();
        status = professional.status();

        publicVisible = professional.publicVisible();

        updatedAt = professional.updatedAt();
    }

    public Professional toDomain() {

        return new Professional(
                id,
                tenantId,
                fullName,
                email,
                phone,
                biography,
                status,
                publicVisible,
                createdAt,
                updatedAt
        );
    }
}
