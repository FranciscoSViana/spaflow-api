package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.CustomerAlreadyExistsException;
import com.spaflow.customer.application.exception.CustomerNotFoundException;
import com.spaflow.customer.application.port.out.CustomerRepositoryPort;
import com.spaflow.customer.domain.model.Customer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CustomerApplicationServiceTest {

    private CustomerRepositoryPort repository;
    private CustomerApplicationService service;

    private final UUID tenantId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        repository = mock(CustomerRepositoryPort.class);
        service = new CustomerApplicationService(repository);
    }

    @Test
    void shouldCreateCustomer() {
        when(repository.existsByTenantIdAndPhone(
                eq(tenantId), eq("11999998888")
        )).thenReturn(false);

        when(repository.save(any(Customer.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Customer result = service.create(
                tenantId,
                "Maria Silva",
                "(11) 99999-8888",
                "maria@email.com",
                null
        );

        assertEquals(tenantId, result.getTenantId());
        assertEquals("11999998888", result.getPhone());

        verify(repository).save(any(Customer.class));
    }

    @Test
    void shouldRejectDuplicatePhone() {
        when(repository.existsByTenantIdAndPhone(
                tenantId, "11999998888"
        )).thenReturn(true);

        assertThrows(
                CustomerAlreadyExistsException.class,
                () -> service.create(
                        tenantId,
                        "Maria",
                        "11999998888",
                        null,
                        null
                )
        );

        verify(repository, never()).save(any());
    }

    @Test
    void shouldRejectCustomerFromAnotherTenant() {
        UUID customerId = UUID.randomUUID();

        when(repository.findByIdAndTenantId(
                customerId, tenantId
        )).thenReturn(Optional.empty());

        assertThrows(
                CustomerNotFoundException.class,
                () -> service.get(tenantId, customerId)
        );

        verify(repository).findByIdAndTenantId(
                customerId, tenantId
        );
    }

    @Test
    void shouldUpdateCustomer() {
        Customer current = Customer.create(
                tenantId, "Maria", "11999998888", null, null
        );

        when(repository.findByIdAndTenantId(
                current.getId(), tenantId
        )).thenReturn(Optional.of(current));

        when(repository.save(any(Customer.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        Customer updated = service.update(
                tenantId,
                current.getId(),
                "Maria Silva",
                "11988887777",
                "maria@email.com",
                null
        );

        assertEquals(current.getId(), updated.getId());
        assertEquals("Maria Silva", updated.getFullName());

        verify(repository).existsByTenantIdAndPhoneAndIdNot(
                tenantId,
                "11988887777",
                current.getId()
        );
    }
}
