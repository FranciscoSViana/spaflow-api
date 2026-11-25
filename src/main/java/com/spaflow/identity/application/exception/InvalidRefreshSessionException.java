package com.spaflow.identity.application.exception;

public class InvalidRefreshSessionException extends RuntimeException {

    public InvalidRefreshSessionException() {
        super("Sessão inválida ou expirada.");
    }
}
