package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerRepositoryPort;
import com.spaflow.customer.domain.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class CustomerPersistenceAdapter
        implements CustomerRepositoryPort {

    private final SpringDataCustomerRepository repository;

    public CustomerPersistenceAdapter(
            SpringDataCustomerRepository repository
    ) {
        this.repository = repository;
    }

    @Override
    public Customer save(Customer customer) {
        CustomerJpaEntity entity = repository
                .findByIdAndTenantId(
                        customer.getId(),
                        customer.getTenantId()
                )
                .orElseGet(() -> new CustomerJpaEntity(customer));

        entity.update(customer);

        return repository.saveAndFlush(entity).toDomain();
    }

    @Override
    public Optional<Customer> findByIdAndTenantId(
            UUID customerId,
            UUID tenantId
    ) {
        return repository
                .findByIdAndTenantId(customerId, tenantId)
                .map(CustomerJpaEntity::toDomain);
    }

    @Override
    public boolean existsByTenantIdAndPhone(
            UUID tenantId,
            String phone
    ) {
        return repository.existsByTenantIdAndPhone(
                tenantId, phone
        );
    }

    @Override
    public boolean existsByTenantIdAndPhoneAndIdNot(
            UUID tenantId,
            String phone,
            UUID customerId
    ) {
        return repository.existsByTenantIdAndPhoneAndIdNot(
                tenantId, phone, customerId
        );
    }

    @Override
    public Page<Customer> search(
            UUID tenantId,
            String search,
            Pageable pageable
    ) {
        return repository.search(
                tenantId, search, pageable
        ).map(CustomerJpaEntity::toDomain);
    }
}
