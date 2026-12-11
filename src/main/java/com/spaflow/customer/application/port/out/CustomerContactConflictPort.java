package com.spaflow.customer.application.port.out;

import java.util.UUID;

public interface CustomerContactConflictPort {

    boolean existsByContact(
            UUID tenantId,
            String email,
            String phone
    );
}
