package com.spaflow.identity.adapter.in.web.dto;

import com.spaflow.identity.application.port.in.IssuedLoginSession;

import java.util.UUID;

public record LoginResponse(
        String accessToken,
        String tokenType,
        UUID userId,
        UUID tenantId,
        String fullName,
        String email,
        String role
) {

    public static LoginResponse from(
            IssuedLoginSession session
    ) {
        var identity = session.identity();

        return new LoginResponse(
                session.accessToken(),
                "Bearer",
                identity.userId(),
                identity.tenantId(),
                identity.fullName(),
                identity.email(),
                identity.role().name()
        );
    }

    @Override
    public String toString() {
        return "LoginResponse[" +
                "accessToken=REDACTED" +
                ", tokenType=" + tokenType +
                ", userId=" + userId +
                ", tenantId=" + tenantId +
                ", fullName=REDACTED" +
                ", email=REDACTED" +
                ", role=" + role +
                "]";
    }
}
