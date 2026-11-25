package com.spaflow.tenant.application.exception;

public class TenantDomainAlreadyExistsException
        extends RuntimeException {

    public TenantDomainAlreadyExistsException(String hostname) {
        super("Hostname já cadastrado: " + hostname);
    }
}
