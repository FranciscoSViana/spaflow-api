package com.spaflow.customer.application.port.in;

import java.util.UUID;

public interface ResolveAuthenticatedCustomerUseCase {

    UUID resolve(
            UUID userId,
            UUID tenantId,
            String phone
    );
}
