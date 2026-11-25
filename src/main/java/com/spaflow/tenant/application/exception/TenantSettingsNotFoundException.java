package com.spaflow.tenant.application.exception;

import java.util.UUID;

public class TenantSettingsNotFoundException
        extends RuntimeException {

    public TenantSettingsNotFoundException(UUID tenantId) {
        super("Configurações não encontradas para o spa: " + tenantId);
    }
}
