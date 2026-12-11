package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtRoleConverterContextTest {

    private final JwtRoleConverter converter =
            new JwtRoleConverter();

    @ParameterizedTest
    @EnumSource(AuthenticationRole.class)
    void shouldConvertEverySupportedRole(
            AuthenticationRole role
    ) {

        Jwt jwt = token(
                role.name(),
                role.context().name(),
                role.isTenant()
                        ? UUID.randomUUID().toString()
                        : null
        );

        var authentication = converter.convert(jwt);

        assertNotNull(authentication);

        assertEquals(
                1,
                authentication.getAuthorities().size()
        );

        assertEquals(
                "ROLE_" + role.name(),
                authentication.getAuthorities()
                        .stream()
                        .map(GrantedAuthority::getAuthority)
                        .findFirst()
                        .orElseThrow()
        );

        assertEquals(
                jwt.getSubject(),
                authentication.getName()
        );
    }

    @Test
    void shouldNotGrantPlatformAuthorityToCustomerContext() {

        Jwt jwt = token(
                "PLATFORM_OWNER",
                "CUSTOMER",
                null
        );

        assertTrue(
                converter.convert(jwt)
                        .getAuthorities()
                        .isEmpty()
        );
    }

    @Test
    void shouldNotGrantTenantAuthorityWithoutTenantId() {

        Jwt jwt = token(
                "TENANT_OWNER",
                "TENANT",
                null
        );

        assertTrue(
                converter.convert(jwt)
                        .getAuthorities()
                        .isEmpty()
        );
    }

    @Test
    void shouldNotGrantCustomerAuthorityWithoutContext() {

        Jwt jwt = token(
                "CUSTOMER",
                null,
                null
        );

        assertTrue(
                converter.convert(jwt)
                        .getAuthorities()
                        .isEmpty()
        );
    }

    @Test
    void shouldNotGrantUnknownAuthority() {

        Jwt jwt = token(
                "SUPER_ADMIN",
                "PLATFORM",
                null
        );

        assertTrue(
                converter.convert(jwt)
                        .getAuthorities()
                        .isEmpty()
        );
    }

    @Test
    void shouldPreserveLegacyTenantAuthority() {

        Jwt jwt = token(
                "TENANT_OWNER",
                null,
                UUID.randomUUID().toString()
        );

        assertEquals(
                "ROLE_TENANT_OWNER",
                converter.convert(jwt)
                        .getAuthorities()
                        .iterator()
                        .next()
                        .getAuthority()
        );
    }

    private Jwt token(
            String role,
            String context,
            String tenantId
    ) {

        Instant now = Instant.now();

        Jwt.Builder builder = Jwt
                .withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(UUID.randomUUID().toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("role", role);

        if (context != null) {
            builder.claim("context", context);
        }

        if (tenantId != null) {
            builder.claim("tenant_id", tenantId);
        }

        return builder.build();
    }
}
