package com.spaflow.identity.application.exception;

public class SecurityAuditPersistenceException extends RuntimeException {

    public SecurityAuditPersistenceException(Throwable cause) {
        super(
                "Falha na persistência da auditoria de segurança.",
                cause
        );
    }
}
