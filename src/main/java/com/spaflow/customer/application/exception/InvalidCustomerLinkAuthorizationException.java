package com.spaflow.customer.application.exception;

public class InvalidCustomerLinkAuthorizationException
        extends RuntimeException {

    public InvalidCustomerLinkAuthorizationException() {

        super("Não foi possível autorizar o vínculo solicitado.");
    }
}
