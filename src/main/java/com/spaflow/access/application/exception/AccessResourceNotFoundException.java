package com.spaflow.access.application.exception;

public final class AccessResourceNotFoundException
        extends RuntimeException {

    public AccessResourceNotFoundException() {

        super(
                "Recurso administrativo não encontrado."
        );
    }
}
