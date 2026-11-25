package com.spaflow.service.application.exception;

public class ServiceNotFoundException extends RuntimeException {
    public ServiceNotFoundException() {
        super("Serviço não encontrado.");
    }
}
