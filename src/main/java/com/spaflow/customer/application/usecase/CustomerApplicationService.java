package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.CustomerAlreadyExistsException;
import com.spaflow.customer.application.exception.CustomerNotFoundException;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.out.CustomerRepositoryPort;
import com.spaflow.customer.domain.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CustomerApplicationService implements ManageCustomersUseCase {

    private final CustomerRepositoryPort repository;

    public CustomerApplicationService(CustomerRepositoryPort repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public Customer create(
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes
    ) {
        Customer customer = Customer.create(
                tenantId, fullName, phone, email, notes
        );

        if (repository.existsByTenantIdAndPhone(
                tenantId, customer.getPhone())) {
            throw new CustomerAlreadyExistsException();
        }

        return repository.save(customer);
    }

    @Override
    @Transactional(readOnly = true)
    public Customer get(UUID tenantId, UUID customerId) {
        return repository.findByIdAndTenantId(
                customerId, tenantId
        ).orElseThrow(CustomerNotFoundException::new);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<Customer> list(
            UUID tenantId,
            String search,
            Pageable pageable
    ) {
        return repository.search(
                tenantId,
                search == null ? "" : search.trim(),
                pageable
        );
    }

    @Override
    @Transactional
    public Customer update(
            UUID tenantId,
            UUID customerId,
            String fullName,
            String phone,
            String email,
            String notes
    ) {
        Customer current = get(tenantId, customerId);

        Customer updated = current.update(
                fullName, phone, email, notes
        );

        if (repository.existsByTenantIdAndPhoneAndIdNot(
                tenantId,
                updated.getPhone(),
                customerId
        )) {
            throw new CustomerAlreadyExistsException();
        }

        return repository.save(updated);
    }
}
