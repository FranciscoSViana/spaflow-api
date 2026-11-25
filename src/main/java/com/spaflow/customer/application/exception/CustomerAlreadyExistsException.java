package com.spaflow.customer.application.exception;

public class CustomerAlreadyExistsException
        extends RuntimeException {

    public CustomerAlreadyExistsException() {
        super("Já existe um cliente com este telefone no estabelecimento.");
    }
}
