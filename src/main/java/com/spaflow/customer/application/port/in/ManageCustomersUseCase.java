package com.spaflow.customer.application.port.in;

import com.spaflow.customer.domain.model.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface ManageCustomersUseCase {

    Customer create(
            UUID tenantId,
            String fullName,
            String phone,
            String email,
            String notes
    );

    Customer get(UUID tenantId, UUID customerId);

    Page<Customer> list(
            UUID tenantId,
            String search,
            Pageable pageable
    );

    Customer update(
            UUID tenantId,
            UUID customerId,
            String fullName,
            String phone,
            String email,
            String notes
    );
}
