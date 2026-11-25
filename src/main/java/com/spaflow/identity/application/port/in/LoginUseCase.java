package com.spaflow.identity.application.port.in;

public interface LoginUseCase {

    AuthenticatedIdentity login(LoginCommand command);
}
