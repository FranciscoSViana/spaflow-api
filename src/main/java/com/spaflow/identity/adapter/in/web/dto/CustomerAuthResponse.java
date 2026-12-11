package com.spaflow.identity.adapter.in.web.dto;

import com.spaflow.identity.application.port.in.IssuedScopedSession;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;

import java.util.UUID;

public record CustomerAuthResponse(

        String accessToken,
        String tokenType,
        UUID userId,
        String email,
        String fullName,
        AuthenticationContext context,
        AuthenticationRole role

) {

    public static CustomerAuthResponse from(
            IssuedScopedSession session
    ) {

        var identity = session.identity();

        return new CustomerAuthResponse(
                session.accessToken(),
                "Bearer",
                identity.userId(),
                identity.email(),
                identity.fullName(),
                identity.context(),
                identity.role()
        );
    }

    @Override
    public String toString() {

        return "CustomerAuthResponse["
                + "userId=" + userId
                + ", context=" + context
                + ", role=" + role
                + ", accessToken=REDACTED]";
    }
}
