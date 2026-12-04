package com.spaflow.identity.application.port.in;

import java.util.UUID;

public record LoginCommand(
        String email,
        String password,
        UUID tenantId
) {

    @Override
    public String toString() {
        return "LoginCommand[" +
                "email=REDACTED" +
                ", password=REDACTED" +
                ", tenantId=" + tenantId +
                "]";
    }
}
