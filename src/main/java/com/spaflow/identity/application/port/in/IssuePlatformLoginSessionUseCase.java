package com.spaflow.identity.application.port.in;

public interface IssuePlatformLoginSessionUseCase {

    IssuedScopedSession issue(
            String email,
            String password,
            SecurityRequestContext context
    );
}
