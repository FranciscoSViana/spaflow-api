package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformOwnerAuthorizationTest {

    private final UUID userId = UUID.randomUUID();

    @Mock
    private JdbcTemplate jdbc;

    @ParameterizedTest
    @EnumSource(
            value = AuthenticationRole.class,
            names = {
                    "TENANT_OWNER",
                    "TENANT_ADMIN",
                    "TENANT_MANAGER",
                    "TENANT_STAFF",
                    "CUSTOMER"
            }
    )
    void shouldRejectNonPlatformContext(
            AuthenticationRole role
    ) {

        assertFalse(
                PlatformOwnerAuthorization.isOwner(
                        authentication(role),
                        jdbc
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldAuthorizeActivePlatformOwner() {

        when(jdbc.queryForObject(
                anyString(),
                eq(Boolean.class),
                eq(userId)
        )).thenReturn(true);

        assertTrue(
                PlatformOwnerAuthorization.isOwner(
                        authentication(
                                AuthenticationRole.PLATFORM_OWNER
                        ),
                        jdbc
                )
        );
    }

    @Test
    void shouldRejectRevokedPlatformMembership() {

        when(jdbc.queryForObject(
                anyString(),
                eq(Boolean.class),
                eq(userId)
        )).thenReturn(false);

        assertFalse(
                PlatformOwnerAuthorization.isOwner(
                        authentication(
                                AuthenticationRole.PLATFORM_OWNER
                        ),
                        jdbc
                )
        );
    }

    @Test
    void shouldRejectNullAuthentication() {

        assertFalse(
                PlatformOwnerAuthorization.isOwner(
                        null,
                        jdbc
                )
        );

        verifyNoInteractions(jdbc);
    }

    private JwtAuthenticationToken authentication(
            AuthenticationRole role
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("role", role.name())
                .claim("context", role.context().name());

        if (role.isTenant()) {
            builder.claim(
                    "tenant_id",
                    UUID.randomUUID().toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
