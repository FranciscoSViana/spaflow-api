package com.spaflow.identity.application.port.in;

public interface RequestCustomerAccountTokenUseCase {

    void resendVerification(String email);

    void requestPasswordReset(String email);
}
