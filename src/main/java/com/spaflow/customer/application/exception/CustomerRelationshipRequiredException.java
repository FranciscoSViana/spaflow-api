package com.spaflow.customer.application.exception;

public class CustomerRelationshipRequiredException
        extends RuntimeException {

    public CustomerRelationshipRequiredException() {

        super(
                "Não foi possível estabelecer automaticamente "
                        + "o relacionamento com este estabelecimento. "
                        + "Solicite a vinculação segura do cadastro."
        );
    }
}
