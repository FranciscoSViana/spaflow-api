package com.spaflow.customer.application.port.out;

import java.util.UUID;

public interface CustomerLinkAdministratorPort {

    boolean canAuthorize(
            UUID administratorUserId,
            UUID tenantId
    );
}
