package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthenticationContextJwtValidatorTest {

    private final AuthenticationContextJwtValidator validator =
            new AuthenticationContextJwtValidator();

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @Test
    void shouldAcceptPlatformContext() {

        assertFalse(
                validator.validate(
                        token(
                                "PLATFORM_OWNER",
                                "PLATFORM",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldAcceptTenantContext() {

        assertFalse(
                validator.validate(
                        token(
                                "TENANT_OWNER",
                                "TENANT",
                                tenantId.toString()
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldAcceptCustomerContext() {

        assertFalse(
                validator.validate(
                        token(
                                "CUSTOMER",
                                "CUSTOMER",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectPlatformRoleInCustomerContext() {

        assertTrue(
                validator.validate(
                        token(
                                "PLATFORM_OWNER",
                                "CUSTOMER",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectCustomerRoleInPlatformContext() {

        assertTrue(
                validator.validate(
                        token(
                                "CUSTOMER",
                                "PLATFORM",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectTenantRoleInPlatformContext() {

        assertTrue(
                validator.validate(
                        token(
                                "TENANT_OWNER",
                                "PLATFORM",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectTenantWithoutTenantId() {

        assertTrue(
                validator.validate(
                        token(
                                "TENANT_ADMIN",
                                "TENANT",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectMalformedTenantId() {

        assertTrue(
                validator.validate(
                        token(
                                "TENANT_ADMIN",
                                "TENANT",
                                "invalid"
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectCustomerWithTenantId() {

        assertTrue(
                validator.validate(
                        token(
                                "CUSTOMER",
                                "CUSTOMER",
                                tenantId.toString()
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectPlatformWithTenantId() {

        assertTrue(
                validator.validate(
                        token(
                                "PLATFORM_OWNER",
                                "PLATFORM",
                                tenantId.toString()
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectUnknownContext() {

        assertTrue(
                validator.validate(
                        token(
                                "CUSTOMER",
                                "UNKNOWN",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectUnknownRole() {

        assertTrue(
                validator.validate(
                        token(
                                "SUPER_ADMIN",
                                "PLATFORM",
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldAcceptLegacyTenantToken() {

        assertFalse(
                validator.validate(
                        token(
                                "TENANT_OWNER",
                                null,
                                tenantId.toString()
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldAcceptLegacyPlatformToken() {

        assertFalse(
                validator.validate(
                        token(
                                "PLATFORM_OWNER",
                                null,
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectCustomerWithoutExplicitContext() {

        assertTrue(
                validator.validate(
                        token(
                                "CUSTOMER",
                                null,
                                null
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectNullJwt() {

        assertTrue(
                validator.validate(null).hasErrors()
        );
    }

    private Jwt token(
            String role,
            String context,
            String tenant
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("role", role);

        if (context != null) {
            builder.claim("context", context);
        }

        if (tenant != null) {
            builder.claim("tenant_id", tenant);
        }

        return builder.build();
    }
}
