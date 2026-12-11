package com.spaflow.identity.application.exception;

public class InvalidCustomerAccountTokenException
        extends RuntimeException {

    public InvalidCustomerAccountTokenException() {

        super("Token inválido ou expirado.");
    }
}
