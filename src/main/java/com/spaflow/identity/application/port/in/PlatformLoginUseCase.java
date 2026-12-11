package com.spaflow.identity.application.port.in;

public interface PlatformLoginUseCase {

    ScopedAuthenticatedIdentity login(
            String email,
            String password
    );
}
