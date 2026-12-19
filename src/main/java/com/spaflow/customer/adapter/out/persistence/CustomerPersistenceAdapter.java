package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerRepositoryPort;
import com.spaflow.customer.domain.model.Customer;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class CustomerPersistenceAdapter
        implements CustomerRepositoryPort {

    private final SpringDataCustomerRepository repository;
    private final EntityManager entityManager;

    public CustomerPersistenceAdapter(
            SpringDataCustomerRepository repository,
            EntityManager entityManager
    ) {
        this.repository = repository;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public Customer save(Customer customer) {
        CustomerJpaEntity entity = repository
                .findByIdAndTenantId(
                        customer.getId(),
                        customer.getTenantId()
                )
                .orElseGet(() -> new CustomerJpaEntity(customer));

        entity.update(customer);

        CustomerJpaEntity saved = repository.saveAndFlush(entity);
        entityManager.refresh(saved);
        return saved.toDomain();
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
                tenantId, search, parseRecordNumber(search), pageable
        ).map(CustomerJpaEntity::toDomain);
    }

    private Long parseRecordNumber(String search) {
        if (search == null || !search.matches("[0-9]+")) {
            return null;
        }
        try {
            long value = Long.parseLong(search.replaceFirst("^0+(?!$)", ""));
            return value > 0 ? value : null;
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
