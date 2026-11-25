package com.spaflow.identity.application.port.in;

public interface IssueLoginSessionUseCase {

    IssuedLoginSession issue(LoginCommand command);
}
