package com.spaflow.identity.application.port.in;

public interface IssueCustomerLoginSessionUseCase {

    IssuedScopedSession issue(
            String email,
            String password,
            SecurityRequestContext context
    );
}