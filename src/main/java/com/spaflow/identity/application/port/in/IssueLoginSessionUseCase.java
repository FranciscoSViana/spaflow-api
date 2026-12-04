package com.spaflow.identity.application.port.in;

public interface IssueLoginSessionUseCase {

    IssuedLoginSession issue(
            LoginCommand command,
            SecurityRequestContext context
    );

    default IssuedLoginSession issue(
            LoginCommand command
    ) {
        return issue(
                command,
                SecurityRequestContext.empty()
        );
    }
}
