
package com.spaflow.tenant.application.exception;

public class TenantAlreadyExistsException extends RuntimeException {

    public TenantAlreadyExistsException(String slug) {
        super("Já existe um spa com o slug: " + slug);
    }
}
