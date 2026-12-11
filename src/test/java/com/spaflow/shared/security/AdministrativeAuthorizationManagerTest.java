package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdministrativeAuthorizationManagerTest {

    private final AdministrativeAuthorizationManager manager =
            new AdministrativeAuthorizationManager();

    private final RequestAuthorizationContext requestContext =
            new RequestAuthorizationContext(
                    new MockHttpServletRequest()
            );

    @ParameterizedTest
    @CsvSource({
            "PLATFORM, PLATFORM_OWNER",
            "PLATFORM, PLATFORM_ADMIN",
            "PLATFORM, PLATFORM_SUPPORT",
            "PLATFORM, PLATFORM_AUDITOR",
            "TENANT, TENANT_OWNER",
            "TENANT, TENANT_ADMIN",
            "TENANT, TENANT_MANAGER",
            "TENANT, TENANT_STAFF"
    })
    void shouldAcceptAdministrativeContext(
            String context,
            String role
    ) {

        var authentication = authentication(
                context,
                role,
                "TENANT".equals(context)
        );

        assertTrue(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectCustomerContext() {

        var authentication = authentication(
                "CUSTOMER",
                "CUSTOMER",
                false
        );

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "CUSTOMER, PLATFORM_OWNER",
            "PLATFORM, CUSTOMER",
            "TENANT, CUSTOMER",
            "PLATFORM, TENANT_OWNER",
            "UNKNOWN, PLATFORM_OWNER"
    })
    void shouldRejectIncompatibleContext(
            String context,
            String role
    ) {

        var authentication = authentication(
                context,
                role,
                "TENANT".equals(context)
        );

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectAnonymousAuthentication() {

        var authentication =
                new AnonymousAuthenticationToken(
                        "anonymous",
                        "anonymousUser",
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_ANONYMOUS"
                                )
                        )
                );

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectMissingAuthentication() {

        assertFalse(
                manager.authorize(
                        () -> null,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectTenantWithoutTenantId() {

        var authentication = authentication(
                "TENANT",
                "TENANT_OWNER",
                false
        );

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectPlatformWithTenantId() {

        var authentication = authentication(
                "PLATFORM",
                "PLATFORM_OWNER",
                true
        );

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    private JwtAuthenticationToken authentication(
            String context,
            String role,
            boolean includeTenant
    ) {

        Instant now = Instant.now();

        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("context", context)
                .claim("role", role);

        if (includeTenant) {

            builder.claim(
                    "tenant_id",
                    UUID.randomUUID().toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_" + role
                        )
                )
        );
    }
}
