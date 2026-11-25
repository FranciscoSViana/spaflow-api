
package com.spaflow.tenant.application.exception;

import java.util.UUID;

public class TenantNotFoundException extends RuntimeException {

    public TenantNotFoundException(UUID id) {
        super("Spa não encontrado: " + id);
    }
}
