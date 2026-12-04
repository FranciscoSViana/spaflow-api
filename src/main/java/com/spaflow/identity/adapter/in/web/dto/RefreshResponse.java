package com.spaflow.identity.adapter.in.web.dto;

import com.spaflow.identity.application.port.in.AuthenticatedIdentity;

import java.util.UUID;

public record RefreshResponse(
        String accessToken,
        String tokenType,
        UUID userId,
        UUID tenantId,
        String fullName,
        String email,
        String role
) {

    public static RefreshResponse from(
            String accessToken,
            AuthenticatedIdentity identity
    ) {
        return new RefreshResponse(
                accessToken,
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
        return "RefreshResponse[" +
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
