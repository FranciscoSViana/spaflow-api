package com.spaflow.identity.application.port.in;

public interface ResetCustomerPasswordUseCase {

    void reset(
            String rawToken,
            String newPassword
    );
}
