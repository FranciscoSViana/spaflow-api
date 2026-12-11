package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationContextResolverTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @ParameterizedTest
    @EnumSource(AuthenticationRole.class)
    void shouldResolveEverySupportedRole(
            AuthenticationRole role
    ) {

        var authentication = authentication(
                role.name(),
                role.context().name(),
                role.isTenant() ? tenantId : null
        );

        assertEquals(
                role.context(),
                AuthenticationContextResolver
                        .resolve(authentication)
                        .orElseThrow()
        );
    }

    @ParameterizedTest
    @EnumSource(AuthenticationRole.class)
    void shouldPreventContextConfusion(
            AuthenticationRole role
    ) {

        var authentication = authentication(
                role.name(),
                role.context().name(),
                role.isTenant() ? tenantId : null
        );

        for (AuthenticationContext context :
                AuthenticationContext.values()) {

            assertEquals(
                    context == role.context(),
                    AuthenticationContextResolver.hasContext(
                            authentication,
                            context
                    )
            );
        }
    }

    @Test
    void shouldRejectCustomerWithPlatformRole() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "CUSTOMER",
                null
        );

        assertTrue(
                AuthenticationContextResolver
                        .resolve(authentication)
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectTenantWithoutTenantId() {

        var authentication = authentication(
                "TENANT_OWNER",
                "TENANT",
                null
        );

        assertFalse(
                AuthenticationContextResolver
                        .isTenant(authentication)
        );
    }

    @Test
    void shouldRejectCustomerWithTenantId() {

        var authentication = authentication(
                "CUSTOMER",
                "CUSTOMER",
                tenantId
        );

        assertFalse(
                AuthenticationContextResolver
                        .isCustomer(authentication)
        );
    }

    @Test
    void shouldRejectPlatformWithTenantId() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "PLATFORM",
                tenantId
        );

        assertFalse(
                AuthenticationContextResolver
                        .isPlatform(authentication)
        );
    }

    @Test
    void shouldPreserveLegacyTenantAuthentication() {

        var authentication = authentication(
                "TENANT_OWNER",
                null,
                tenantId
        );

        assertTrue(
                AuthenticationContextResolver
                        .isTenant(authentication)
        );
    }

    @Test
    void shouldPreserveLegacyPlatformAuthentication() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                null,
                null
        );

        assertTrue(
                AuthenticationContextResolver
                        .isPlatform(authentication)
        );
    }

    @Test
    void shouldRejectLegacyCustomerAuthentication() {

        var authentication = authentication(
                "CUSTOMER",
                null,
                null
        );

        assertTrue(
                AuthenticationContextResolver
                        .resolve(authentication)
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectUnknownRole() {

        var authentication = authentication(
                "SUPER_ADMIN",
                "PLATFORM",
                null
        );

        assertTrue(
                AuthenticationContextResolver
                        .resolve(authentication)
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectUnauthenticatedJwt() {

        var authentication = authentication(
                "PLATFORM_OWNER",
                "PLATFORM",
                null
        );

        authentication.setAuthenticated(false);

        assertTrue(
                AuthenticationContextResolver
                        .resolve(authentication)
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectNonJwtAuthentication() {

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        "admin",
                        "password",
                        List.of()
                );

        assertTrue(
                AuthenticationContextResolver
                        .resolve(authentication)
                        .isEmpty()
        );
    }

    @Test
    void shouldRejectNullAuthentication() {

        assertTrue(
                AuthenticationContextResolver
                        .resolve(null)
                        .isEmpty()
        );
    }

    private JwtAuthenticationToken authentication(
            String role,
            String context,
            UUID tenant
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
            builder.claim("tenant_id", tenant.toString());
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
