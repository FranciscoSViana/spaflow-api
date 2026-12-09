package com.spaflow.shared.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CurrentTenantProviderHardeningTest {

    private final CurrentTenantProvider provider =
            new CurrentTenantProvider();

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldResolveTenantFromAuthenticatedJwt() {

        UUID tenantId = UUID.randomUUID();

        setJwtAuthentication(
                tenantId.toString(),
                true
        );

        assertEquals(
                tenantId,
                provider.requireTenantId()
        );
    }

    @Test
    void shouldRejectMissingAuthentication() {

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectNonJwtAuthentication() {

        var authentication =
                new UsernamePasswordAuthenticationToken(
                        "user",
                        null,
                        List.of()
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectUnauthenticatedJwt() {

        setJwtAuthentication(
                UUID.randomUUID().toString(),
                false
        );

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectMissingTenantClaim() {

        setJwtAuthentication(null, true);

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectEmptyTenantClaim() {

        setJwtAuthentication("", true);

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectBlankTenantClaim() {

        setJwtAuthentication("   ", true);

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldRejectMalformedTenantClaim() {

        setJwtAuthentication(
                "invalid-tenant-id",
                true
        );

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldNotReuseTenantAfterContextIsCleared() {

        UUID tenantId = UUID.randomUUID();

        setJwtAuthentication(
                tenantId.toString(),
                true
        );

        assertEquals(
                tenantId,
                provider.requireTenantId()
        );

        SecurityContextHolder.clearContext();

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                provider::requireTenantId
        );
    }

    @Test
    void shouldResolveTenantFromCurrentAuthenticationOnly() {

        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        setJwtAuthentication(
                tenantA.toString(),
                true
        );

        assertEquals(
                tenantA,
                provider.requireTenantId()
        );

        setJwtAuthentication(
                tenantB.toString(),
                true
        );

        assertEquals(
                tenantB,
                provider.requireTenantId()
        );
    }

    private void setJwtAuthentication(
            String tenantClaim,
            boolean authenticated
    ) {

        Instant now = Instant.now();

        Map<String, Object> claims = new HashMap<>();

        claims.put(
                "sub",
                UUID.randomUUID().toString()
        );

        if (tenantClaim != null) {
            claims.put("tenant_id", tenantClaim);
        }

        Jwt jwt = new Jwt(
                "tenant-context-test-token",
                now,
                now.plusSeconds(3600),
                Map.of("alg", "none"),
                claims
        );

        JwtAuthenticationToken authentication =
                new JwtAuthenticationToken(
                        jwt,
                        List.of()
                );

        authentication.setAuthenticated(authenticated);

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }
}
