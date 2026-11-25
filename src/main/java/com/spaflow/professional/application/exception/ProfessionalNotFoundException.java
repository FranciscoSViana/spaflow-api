package com.spaflow.professional.application.exception;

public class ProfessionalNotFoundException extends RuntimeException {

    public ProfessionalNotFoundException() {
        super("Profissional não encontrado.");
    }
}
