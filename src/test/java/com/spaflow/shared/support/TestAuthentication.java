package com.spaflow.shared.support;

import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;

import java.util.Objects;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;

public final class TestAuthentication {

    private TestAuthentication() {
    }

    public static JwtRequestPostProcessor tenant(
            UUID userId,
            UUID tenantId,
            String role
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(role);

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim("tenant_id", tenantId.toString())
                        .claim("context", "TENANT")
                        .claim("role", role))
                .authorities(
                        new SimpleGrantedAuthority("ROLE_" + role)
                );
    }

    public static JwtRequestPostProcessor platform(
            UUID userId,
            String role
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(role);

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim("context", "PLATFORM")
                        .claim("role", role))
                .authorities(
                        new SimpleGrantedAuthority("ROLE_" + role)
                );
    }

    public static JwtRequestPostProcessor customer(
            UUID userId
    ) {

        Objects.requireNonNull(userId);

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim("context", "CUSTOMER")
                        .claim("role", "CUSTOMER"))
                .authorities(
                        new SimpleGrantedAuthority("ROLE_CUSTOMER")
                );
    }
}
