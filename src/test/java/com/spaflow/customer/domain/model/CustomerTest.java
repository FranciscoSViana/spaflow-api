package com.spaflow.customer.domain.model;

import com.spaflow.customer.domain.exception.CustomerDomainException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerTest {

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void shouldCreateCustomer() {
        Customer customer = Customer.create(
                tenantId,
                "  Maria   Silva  ",
                "(11) 99999-8888",
                "MARIA@EMAIL.COM",
                "Cliente prefere atendimento pela manhã."
        );

        assertNotNull(customer.getId());
        assertEquals(tenantId, customer.getTenantId());
        assertEquals("Maria Silva", customer.getFullName());
        assertEquals("11999998888", customer.getPhone());
        assertEquals("maria@email.com", customer.getEmail());
        assertNotNull(customer.getCreatedAt());
        assertNotNull(customer.getUpdatedAt());
    }

    @Test
    void shouldRejectBlankName() {
        assertThrows(
                CustomerDomainException.class,
                () -> Customer.create(
                        tenantId, " ", "11999998888", null, null
                )
        );
    }

    @Test
    void shouldRejectInvalidPhone() {
        assertThrows(
                CustomerDomainException.class,
                () -> Customer.create(
                        tenantId, "Maria", "123", null, null
                )
        );
    }

    @Test
    void shouldRejectInvalidEmail() {
        assertThrows(
                CustomerDomainException.class,
                () -> Customer.create(
                        tenantId, "Maria",
                        "11999998888", "email-invalido", null
                )
        );
    }

    @Test
    void shouldPreserveIdentityWhenUpdating() {
        Customer original = Customer.create(
                tenantId,
                "Maria",
                "11999998888",
                null,
                null
        );

        Customer updated = original.update(
                "Maria Silva",
                "11988887777",
                "maria@email.com",
                "Atualizado"
        );

        assertEquals(original.getId(), updated.getId());
        assertEquals(original.getTenantId(), updated.getTenantId());
        assertEquals(original.getCreatedAt(), updated.getCreatedAt());
        assertEquals("Maria Silva", updated.getFullName());
        assertEquals("11988887777", updated.getPhone());
    }

    @Test
    void shouldRejectMissingTenant() {
        assertThrows(
                CustomerDomainException.class,
                () -> Customer.create(
                        null, "Maria", "11999998888", null, null
                )
        );
    }
}
