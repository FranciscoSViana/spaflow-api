package com.spaflow.identity.application.port.in;

public interface RegisterCustomerAccountUseCase {

    void register(
            String fullName,
            String email,
            String password
    );
}
