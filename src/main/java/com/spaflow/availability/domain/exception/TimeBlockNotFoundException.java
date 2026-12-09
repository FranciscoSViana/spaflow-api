package com.spaflow.availability.domain.exception;

public final class TimeBlockNotFoundException
        extends RuntimeException {

    public TimeBlockNotFoundException() {
        super("Bloqueio não encontrado.");
    }
}
