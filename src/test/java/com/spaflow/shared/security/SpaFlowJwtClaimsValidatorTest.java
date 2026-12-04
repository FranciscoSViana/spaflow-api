package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpaFlowJwtClaimsValidatorTest {

    private static final String USER_ID = UUID.randomUUID().toString();

    private static final String TENANT_ID = UUID.randomUUID().toString();

    private final SpaFlowJwtClaimsValidator validator = new SpaFlowJwtClaimsValidator();

    @ParameterizedTest
    @ValueSource(strings = {
            "TENANT_OWNER",
            "TENANT_ADMIN",
            "TENANT_MANAGER",
            "TENANT_STAFF"
    })
    void shouldAcceptValidTenantRoles(String role) {

        assertValid(
                token(USER_ID, TENANT_ID, role, true)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PLATFORM_OWNER",
            "PLATFORM_ADMIN",
            "PLATFORM_SUPPORT",
            "PLATFORM_AUDITOR"
    })
    void shouldAcceptPlatformRolesWithoutTenant(String role) {

        assertValid(
                token(USER_ID, null, role, true)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PLATFORM_OWNER",
            "PLATFORM_ADMIN",
            "PLATFORM_SUPPORT",
            "PLATFORM_AUDITOR"
    })
    void shouldAcceptPlatformRolesWithValidTenant(String role) {

        assertValid(
                token(USER_ID, TENANT_ID, role, true)
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-subject",
            "1-1-1-1-1"
    })
    void shouldRejectInvalidSubject(String subject) {

        assertInvalid(
                token(
                        subject,
                        TENANT_ID,
                        "TENANT_OWNER",
                        true
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-tenant",
            "1-1-1-1-1"
    })
    void shouldRejectInvalidTenantContext(String tenantId) {

        assertInvalid(
                token(
                        USER_ID,
                        tenantId,
                        "TENANT_OWNER",
                        true
                )
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "UNKNOWN_ROLE",
            "ROLE_TENANT_OWNER",
            "tenant_owner"
    })
    void shouldRejectInvalidRole(String role) {

        assertInvalid(
                token(USER_ID, TENANT_ID, role, true)
        );
    }

    @Test
    void shouldRejectMissingExpiration() {

        assertInvalid(
                token(
                        USER_ID,
                        TENANT_ID,
                        "TENANT_OWNER",
                        false
                )
        );
    }

    @Test
    void shouldRejectInvalidPlatformTenantContext() {

        assertInvalid(
                token(
                        USER_ID,
                        "invalid-tenant",
                        "PLATFORM_OWNER",
                        true
                )
        );
    }

    @Test
    void shouldRejectNullToken() {

        assertInvalid(null);
    }

    @Test
    void shouldRejectNonStringSubject() {

        Jwt jwt = baseToken(true)
                .claim("sub", 123)
                .claim("tenant_id", TENANT_ID)
                .claim("role", "TENANT_OWNER")
                .build();

        assertInvalid(jwt);
    }

    @Test
    void shouldRejectNonStringTenant() {

        Jwt jwt = baseToken(true)
                .subject(USER_ID)
                .claim("tenant_id", 123)
                .claim("role", "TENANT_OWNER")
                .build();

        assertInvalid(jwt);
    }

    @Test
    void shouldRejectNonStringRole() {

        Jwt jwt = baseToken(true)
                .subject(USER_ID)
                .claim("tenant_id", TENANT_ID)
                .claim("role", 123)
                .build();

        assertInvalid(jwt);
    }

    private Jwt token(
            String subject,
            String tenantId,
            String role,
            boolean includeExpiration
    ) {

        Jwt.Builder builder = baseToken(includeExpiration);

        if (subject != null) {
            builder.claim("sub", subject);
        }

        if (tenantId != null) {
            builder.claim("tenant_id", tenantId);
        }

        if (role != null) {
            builder.claim("role", role);
        }

        return builder.build();
    }

    private Jwt.Builder baseToken(boolean includeExpiration) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .issuedAt(now);

        if (includeExpiration) {
            builder.expiresAt(now.plusSeconds(600));
        }

        return builder;
    }

    private void assertValid(Jwt jwt) {

        var result = validator.validate(jwt);

        assertFalse(result.hasErrors());
    }

    private void assertInvalid(Jwt jwt) {

        var result = validator.validate(jwt);

        assertTrue(result.hasErrors());

        assertTrue(
                result.getErrors()
                        .stream()
                        .anyMatch(error ->
                                "invalid_token".equals(
                                        error.getErrorCode()
                                )
                        )
        );
    }
}
