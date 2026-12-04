package com.spaflow.identity.security;

import com.spaflow.identity.adapter.in.web.dto.LoginRequest;
import com.spaflow.identity.adapter.in.web.dto.LoginResponse;
import com.spaflow.identity.adapter.in.web.dto.RefreshResponse;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.IssuedLoginSession;
import com.spaflow.identity.application.port.in.LoginCommand;
import com.spaflow.identity.application.port.in.RotatedRefreshToken;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.TenantRole;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SensitiveIdentityRecordsTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final String EMAIL = "security-test@example.test";

    private static final String FULL_NAME = "Sensitive Test User";

    private static final String PASSWORD = "sensitive-test-password";

    private static final String ACCESS_TOKEN = "sensitive-test-access-token";

    private static final String REFRESH_TOKEN = "R".repeat(43);

    private static final String TOKEN_HASH = "a".repeat(64);

    private static final Instant NOW = Instant.parse("2026-12-04T15:00:00Z");

    private static final Instant REFRESH_EXPIRES_AT = NOW.plus(Duration.ofDays(7));

    private AuthenticatedIdentity identity() {

        return new AuthenticatedIdentity(
                USER_ID,
                TENANT_ID,
                EMAIL,
                FULL_NAME,
                TenantRole.TENANT_ADMIN
        );
    }

    private IssuedLoginSession issuedSession() {

        return new IssuedLoginSession(
                ACCESS_TOKEN,
                REFRESH_TOKEN,
                identity(),
                REFRESH_EXPIRES_AT
        );
    }

    @Test
    void shouldRedactLoginRequest() {

        LoginRequest request = new LoginRequest(
                EMAIL,
                PASSWORD,
                TENANT_ID
        );

        String representation = request.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(PASSWORD)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertTrue(
                        representation.contains(
                                "password=REDACTED"
                        )
                ),
                () -> assertTrue(
                        representation.contains(
                                TENANT_ID.toString()
                        )
                ),
                () -> assertEquals(
                        PASSWORD,
                        request.password()
                ),
                () -> assertEquals(
                        EMAIL,
                        request.email()
                )
        );
    }

    @Test
    void shouldRedactLoginCommand() {

        LoginCommand command = new LoginCommand(
                EMAIL,
                PASSWORD,
                TENANT_ID
        );

        String representation = command.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(PASSWORD)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertTrue(
                        representation.contains(
                                "password=REDACTED"
                        )
                ),
                () -> assertEquals(
                        PASSWORD,
                        command.password()
                ),
                () -> assertEquals(
                        EMAIL,
                        command.email()
                )
        );
    }

    @Test
    void shouldRedactLoginResponse() {

        LoginResponse response =
                LoginResponse.from(issuedSession());

        String representation = response.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(ACCESS_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertFalse(
                        representation.contains(FULL_NAME)
                ),
                () -> assertTrue(
                        representation.contains(
                                "accessToken=REDACTED"
                        )
                ),
                () -> assertEquals(
                        ACCESS_TOKEN,
                        response.accessToken()
                ),
                () -> assertEquals(
                        USER_ID,
                        response.userId()
                ),
                () -> assertEquals(
                        TENANT_ID,
                        response.tenantId()
                )
        );
    }

    @Test
    void shouldRedactRefreshResponse() {

        RefreshResponse response =
                RefreshResponse.from(
                        ACCESS_TOKEN,
                        identity()
                );

        String representation = response.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(ACCESS_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertFalse(
                        representation.contains(FULL_NAME)
                ),
                () -> assertTrue(
                        representation.contains(
                                "accessToken=REDACTED"
                        )
                ),
                () -> assertEquals(
                        ACCESS_TOKEN,
                        response.accessToken()
                ),
                () -> assertEquals(
                        USER_ID,
                        response.userId()
                )
        );
    }

    @Test
    void shouldRedactIssuedLoginSession() {

        IssuedLoginSession session = issuedSession();

        String representation = session.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(ACCESS_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(REFRESH_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertFalse(
                        representation.contains(FULL_NAME)
                ),
                () -> assertTrue(
                        representation.contains(
                                "accessToken=REDACTED"
                        )
                ),
                () -> assertTrue(
                        representation.contains(
                                "refreshToken=REDACTED"
                        )
                ),
                () -> assertEquals(
                        ACCESS_TOKEN,
                        session.accessToken()
                ),
                () -> assertEquals(
                        REFRESH_TOKEN,
                        session.refreshToken()
                ),
                () -> assertEquals(
                        identity(),
                        session.identity()
                ),
                () -> assertEquals(
                        REFRESH_EXPIRES_AT,
                        session.refreshExpiresAt()
                )
        );
    }

    @Test
    void shouldRedactRotatedRefreshToken() {

        RotatedRefreshToken rotated =
                new RotatedRefreshToken(
                        ACCESS_TOKEN,
                        REFRESH_TOKEN,
                        identity(),
                        REFRESH_EXPIRES_AT
                );

        String representation = rotated.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(ACCESS_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(REFRESH_TOKEN)
                ),
                () -> assertFalse(
                        representation.contains(EMAIL)
                ),
                () -> assertFalse(
                        representation.contains(FULL_NAME)
                ),
                () -> assertTrue(
                        representation.contains(
                                "accessToken=REDACTED"
                        )
                ),
                () -> assertTrue(
                        representation.contains(
                                "refreshToken=REDACTED"
                        )
                ),
                () -> assertEquals(
                        ACCESS_TOKEN,
                        rotated.accessToken()
                ),
                () -> assertEquals(
                        REFRESH_TOKEN,
                        rotated.refreshToken()
                ),
                () -> assertEquals(
                        identity(),
                        rotated.identity()
                ),
                () -> assertEquals(
                        REFRESH_EXPIRES_AT,
                        rotated.refreshExpiresAt()
                )
        );
    }

    @Test
    void shouldRedactRefreshSessionHash() {

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                UUID.randomUUID(),
                USER_ID,
                TENANT_ID,
                TOKEN_HASH,
                NOW,
                NOW.plusSeconds(3600),
                null,
                null
        );

        String representation = session.toString();

        assertAll(
                () -> assertFalse(
                        representation.contains(TOKEN_HASH)
                ),
                () -> assertTrue(
                        representation.contains(
                                "tokenHash=REDACTED"
                        )
                ),
                () -> assertTrue(
                        representation.contains(
                                session.id().toString()
                        )
                ),
                () -> assertTrue(
                        representation.contains(
                                session.familyId().toString()
                        )
                ),
                () -> assertEquals(
                        TOKEN_HASH,
                        session.tokenHash()
                ),
                () -> assertTrue(
                        session.isActive(NOW)
                )
        );
    }
}
