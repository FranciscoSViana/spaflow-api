package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerAccountLink;

import java.util.Optional;
import java.util.UUID;

public interface CustomerAccountLinkRepositoryPort {

    Optional<CustomerAccountLink> findByUserIdAndTenantId(
            UUID userId,
            UUID tenantId
    );

    Optional<CustomerAccountLink> findByTenantIdAndCustomerId(
            UUID tenantId,
            UUID customerId
    );

    void save(CustomerAccountLink link);

    boolean insertIfAbsent(CustomerAccountLink link);
}
