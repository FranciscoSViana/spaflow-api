package com.spaflow.customer.application.port.out;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface CustomerIdentityRepositoryPort {

    Optional<UUID> findByPhone(
            UUID tenantId,
            String phone
    );

    Set<UUID> findByEmail(
            UUID tenantId,
            String email
    );
}
