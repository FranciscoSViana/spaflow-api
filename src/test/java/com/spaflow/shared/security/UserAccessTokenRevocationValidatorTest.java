package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.UserAccessTokenRevocationPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class UserAccessTokenRevocationValidatorTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private UserAccessTokenRevocationPort revocations;

    private UserAccessTokenRevocationValidator validator;

    private UUID userId;

    @BeforeEach
    void setUp() {

        revocations =
                mock(UserAccessTokenRevocationPort.class);

        validator =
                new UserAccessTokenRevocationValidator(
                        revocations
                );

        userId = UUID.randomUUID();
    }

    @Test
    void shouldAcceptWhenNoRevocationExists() {

        when(revocations.findRevokedBefore(userId))
                .thenReturn(Optional.empty());

        assertFalse(
                validator.validate(
                        jwt(NOW, "CUSTOMER")
                ).hasErrors()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "CUSTOMER",
            "PLATFORM",
            "TENANT"
    })
    void shouldRejectRevokedTokenInEveryContext(
            String context
    ) {

        when(revocations.findRevokedBefore(userId))
                .thenReturn(Optional.of(NOW));

        assertTrue(
                validator.validate(
                        jwt(
                                NOW.minusSeconds(60),
                                context
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectTokenIssuedAtRevocationTime() {

        when(revocations.findRevokedBefore(userId))
                .thenReturn(Optional.of(NOW));

        assertTrue(
                validator.validate(
                        jwt(NOW, "CUSTOMER")
                ).hasErrors()
        );
    }

    @Test
    void shouldAcceptTokenIssuedAfterRevocation() {

        when(revocations.findRevokedBefore(userId))
                .thenReturn(Optional.of(NOW));

        assertFalse(
                validator.validate(
                        jwt(
                                NOW.plusSeconds(1),
                                "CUSTOMER"
                        )
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectInvalidSubject() {

        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject("invalid")
                .issuedAt(NOW)
                .expiresAt(NOW.plusSeconds(600))
                .build();

        assertTrue(
                validator.validate(token).hasErrors()
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldRejectMissingIssuedAt() {

        Jwt token = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .expiresAt(NOW.plusSeconds(600))
                .build();

        assertTrue(
                validator.validate(token).hasErrors()
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldRejectWhenDatabaseIsUnavailable() {

        when(revocations.findRevokedBefore(userId))
                .thenThrow(
                        new DataAccessResourceFailureException(
                                "Database unavailable"
                        )
                );

        assertTrue(
                validator.validate(
                        jwt(NOW, "CUSTOMER")
                ).hasErrors()
        );
    }

    @Test
    void shouldRejectNullToken() {

        assertTrue(
                validator.validate(null).hasErrors()
        );

        verifyNoInteractions(revocations);
    }

    private Jwt jwt(
            Instant issuedAt,
            String context
    ) {

        String role = switch (context) {

            case "PLATFORM" -> "PLATFORM_OWNER";

            case "TENANT" -> "TENANT_OWNER";

            default -> "CUSTOMER";
        };

        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plusSeconds(600))
                .claim("context", context)
                .claim("role", role);

        if ("TENANT".equals(context)) {

            builder.claim(
                    "tenant_id",
                    UUID.randomUUID().toString()
            );
        }

        return builder.build();
    }
}
