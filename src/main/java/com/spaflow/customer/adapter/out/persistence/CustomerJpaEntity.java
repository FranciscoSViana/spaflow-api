package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.domain.model.Customer;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customers")
public class CustomerJpaEntity {

    @Id
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false, updatable = false)
    private UUID tenantId;

    @Column(name = "record_number", nullable = false, insertable = false, updatable = false)
    private Long recordNumber;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "phone", nullable = false, length = 20)
    private String phone;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "notes", columnDefinition = "text")
    private String notes;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected CustomerJpaEntity() {
    }

    public CustomerJpaEntity(Customer customer) {
        this.id = customer.getId();
        this.tenantId = customer.getTenantId();
        this.createdAt = customer.getCreatedAt();
        update(customer);
    }

    public void update(Customer customer) {
        if (!id.equals(customer.getId())
                || !tenantId.equals(customer.getTenantId())) {
            throw new IllegalArgumentException(
                    "Não é permitido alterar a identidade do cliente."
            );
        }

        this.fullName = customer.getFullName();
        this.phone = customer.getPhone();
        this.email = customer.getEmail();
        this.notes = customer.getNotes();
        this.updatedAt = customer.getUpdatedAt();
    }

    public Customer toDomain() {
        return Customer.restore(
                id,
                tenantId,
                fullName,
                phone,
                email,
                notes,
                createdAt,
                updatedAt,
                recordNumber
        );
    }
}
