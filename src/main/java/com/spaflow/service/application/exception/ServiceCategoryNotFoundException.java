package com.spaflow.service.application.exception;

public class ServiceCategoryNotFoundException extends RuntimeException {
    public ServiceCategoryNotFoundException() {
        super("Categoria não encontrada ou inativa.");
    }
}
