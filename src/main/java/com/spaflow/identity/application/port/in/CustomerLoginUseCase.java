package com.spaflow.identity.application.port.in;

public interface CustomerLoginUseCase {

    ScopedAuthenticatedIdentity login(
            String email,
            String password
    );
}
