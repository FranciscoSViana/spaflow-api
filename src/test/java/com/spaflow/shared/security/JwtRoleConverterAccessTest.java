package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtRoleConverterAccessTest {

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private final JwtRoleConverter converter =
            new JwtRoleConverter();

    private Jwt token(
            String role,
            String context,
            UUID tenantId
    ) {

        var builder = Jwt.withTokenValue("test")
                .header("alg", "RS256")
                .subject(USER_ID.toString())
                .issuedAt(
                        Instant.parse("2026-01-01T00:00:00Z")
                )
                .expiresAt(
                        Instant.parse("2027-01-01T00:00:00Z")
                );

        if (role != null) {
            builder.claim("role", role);
        }

        if (context != null) {
            builder.claim("context", context);
        }

        if (tenantId != null) {
            builder.claim(
                    "tenant_id",
                    tenantId.toString()
            );
        }

        return builder.build();
    }

    @Test
    void staffRecognized() {

        var authentication = converter.convert(
                token(
                        "TENANT_STAFF",
                        "TENANT",
                        TENANT_ID
                )
        );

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

        var authentication = converter.convert(
                token(
                        "ROOT_SUPERUSER",
                        "TENANT",
                        TENANT_ID
                )
        );

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }

    @Test
    void absentRoleHasNoAuthorities() {

        var authentication = converter.convert(
                token(
                        null,
                        "TENANT",
                        TENANT_ID
                )
        );

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }

    @Test
    void tenantRoleWithoutTenantHasNoAuthorities() {

        var authentication = converter.convert(
                token(
                        "TENANT_STAFF",
                        "TENANT",
                        null
                )
        );

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }

    @Test
    void customerWithTenantHasNoAuthorities() {

        var authentication = converter.convert(
                token(
                        "CUSTOMER",
                        "CUSTOMER",
                        TENANT_ID
                )
        );

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }

    @Test
    void incompatibleContextHasNoAuthorities() {

        var authentication = converter.convert(
                token(
                        "TENANT_STAFF",
                        "CUSTOMER",
                        TENANT_ID
                )
        );

        assertTrue(
                authentication.getAuthorities().isEmpty()
        );
    }
}
