package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepositoryPort {

    Customer save(Customer customer);

    Optional<Customer> findByIdAndTenantId(
            UUID customerId,
            UUID tenantId
    );

    boolean existsByTenantIdAndPhone(
            UUID tenantId,
            String phone
    );

    boolean existsByTenantIdAndPhoneAndIdNot(
            UUID tenantId,
            String phone,
            UUID customerId
    );

    Page<Customer> search(
            UUID tenantId,
            String search,
            Pageable pageable
    );
}
