package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtRoleConverterAccessTest {

    private final JwtRoleConverter converter =
            new JwtRoleConverter();

    private Jwt token(String role) {

        var builder = Jwt.withTokenValue("test")
                .header("alg", "RS256")
                .subject("user")
                .issuedAt(
                        Instant.parse("2026-01-01T00:00:00Z")
                )
                .expiresAt(
                        Instant.parse("2027-01-01T00:00:00Z")
                );

        if (role != null) {
            builder.claim("role", role);
        }

        return builder.build();
    }

    @Test
    void staffRecognized() {

        var authentication =
                converter.convert(token("TENANT_STAFF"));

        assertTrue(
                authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                authority.getAuthority()
                                        .equals("ROLE_TENANT_STAFF")
                        )
        );
    }

    @Test
    void unknownRoleHasNoAuthorities() {

        var authentication =
                converter.convert(token("ROOT_SUPERUSER"));

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }

    @Test
    void absentRoleHasNoAuthorities() {

        var authentication =
                converter.convert(token(null));

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }
}
