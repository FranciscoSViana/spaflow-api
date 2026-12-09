package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtTemporalClaimsHardeningTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private static final String USER_ID =
            UUID.randomUUID().toString();

    private static final String TENANT_ID =
            UUID.randomUUID().toString();

    private final SpaFlowJwtClaimsValidator validator =
            new SpaFlowJwtClaimsValidator(
                    Clock.fixed(NOW, ZoneOffset.UTC)
            );

    @Test
    void shouldAcceptValidToken() {

        assertAccepted(
                token(
                        NOW.minusSeconds(30),
                        NOW.plusSeconds(300)
                ).build()
        );
    }

    @Test
    void shouldAcceptMaximumLifetime() {

        assertAccepted(
                token(
                        NOW,
                        NOW.plusSeconds(900)
                ).build()
        );
    }

    @Test
    void shouldRejectLifetimeAboveMaximum() {

        assertRejected(
                token(
                        NOW,
                        NOW.plusSeconds(901)
                ).build()
        );
    }

    @Test
    void shouldRejectMissingIssuedAt() {

        assertRejected(
                token(
                        null,
                        NOW.plusSeconds(300)
                ).build()
        );
    }

    @Test
    void shouldRejectMissingExpiration() {

        assertRejected(
                token(
                        NOW,
                        null
                ).build()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 30, 60})
    void shouldAcceptIssuedAtWithinClockSkew(
            long seconds
    ) {

        Instant issuedAt = NOW.plusSeconds(seconds);

        assertAccepted(
                token(
                        issuedAt,
                        issuedAt.plusSeconds(300)
                ).build()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {61, 120, 600})
    void shouldRejectFutureIssuedAt(
            long seconds
    ) {

        Instant issuedAt = NOW.plusSeconds(seconds);

        assertRejected(
                token(
                        issuedAt,
                        issuedAt.plusSeconds(300)
                ).build()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 30, 59})
    void shouldAcceptExpirationWithinClockSkew(
            long seconds
    ) {

        assertAccepted(
                token(
                        NOW.minusSeconds(300),
                        NOW.minusSeconds(seconds)
                ).build()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {60, 61, 300})
    void shouldRejectExpiredToken(
            long seconds
    ) {

        Instant expiresAt = NOW.minusSeconds(seconds);

        assertRejected(
                token(
                        expiresAt.minusSeconds(300),
                        expiresAt
                ).build()
        );
    }

    @Test
    void shouldAcceptNotBeforeWithinClockSkew() {

        assertAccepted(
                token(
                        NOW,
                        NOW.plusSeconds(300)
                )
                        .notBefore(NOW.plusSeconds(60))
                        .build()
        );
    }

    @Test
    void shouldRejectFutureNotBefore() {

        assertRejected(
                token(
                        NOW,
                        NOW.plusSeconds(300)
                )
                        .notBefore(NOW.plusSeconds(61))
                        .build()
        );
    }

    @Test
    void shouldRejectNotBeforeEqualToExpiration() {

        Instant expiration = NOW.plusSeconds(300);

        assertRejected(
                token(
                        NOW,
                        expiration
                )
                        .notBefore(expiration)
                        .build()
        );
    }

    @Test
    void shouldRejectNotBeforeAfterExpiration() {

        assertRejected(
                token(
                        NOW,
                        NOW.plusSeconds(300)
                )
                        .notBefore(NOW.plusSeconds(301))
                        .build()
        );
    }

    @Test
    void shouldRejectMissingTenantForTenantRole() {

        Jwt jwt = token(
                NOW,
                NOW.plusSeconds(300)
        )
                .claims(claims ->
                        claims.remove("tenant_id")
                )
                .build();

        assertRejected(jwt);
    }

    @Test
    void shouldAcceptPlatformRoleWithoutTenant() {

        Jwt jwt = token(
                NOW,
                NOW.plusSeconds(300)
        )
                .claim("role", "PLATFORM_OWNER")
                .claims(claims ->
                        claims.remove("tenant_id")
                )
                .build();

        assertAccepted(jwt);
    }

    @Test
    void shouldRejectInvalidPlatformTenant() {

        Jwt jwt = token(
                NOW,
                NOW.plusSeconds(300)
        )
                .claim("role", "PLATFORM_OWNER")
                .claim("tenant_id", "invalid-tenant")
                .build();

        assertRejected(jwt);
    }

    @Test
    void shouldRejectUnknownRole() {

        assertRejected(
                token(
                        NOW,
                        NOW.plusSeconds(300)
                )
                        .claim("role", "UNKNOWN_ROLE")
                        .build()
        );
    }

    @Test
    void shouldRejectInvalidSubject() {

        assertRejected(
                token(
                        NOW,
                        NOW.plusSeconds(300)
                )
                        .subject("invalid-user")
                        .build()
        );
    }

    @Test
    void shouldRejectNullToken() {

        assertTrue(
                validator.validate(null).hasErrors()
        );
    }

    private Jwt.Builder token(
            Instant issuedAt,
            Instant expiresAt
    ) {

        Jwt.Builder builder = Jwt.withTokenValue(
                        "test-token"
                )
                .header("alg", "RS256")
                .subject(USER_ID)
                .claim("role", "TENANT_OWNER")
                .claim("tenant_id", TENANT_ID);

        if (issuedAt != null) {

            builder.issuedAt(issuedAt);
        }

        if (expiresAt != null) {

            builder.expiresAt(expiresAt);
        }

        return builder;
    }

    private void assertAccepted(Jwt jwt) {

        var result = validator.validate(jwt);

        assertFalse(
                result.hasErrors(),
                () -> result.getErrors().toString()
        );
    }

    private void assertRejected(Jwt jwt) {

        assertTrue(
                validator.validate(jwt).hasErrors()
        );
    }
}
