package com.spaflow.identity.application.port.in;

public interface VerifyCustomerEmailUseCase {

    void verify(
            String rawToken,
            String password
    );
}
