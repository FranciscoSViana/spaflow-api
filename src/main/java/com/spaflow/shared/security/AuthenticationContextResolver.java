package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Optional;

public final class AuthenticationContextResolver {

    private static final AuthenticationContextJwtValidator VALIDATOR =
            new AuthenticationContextJwtValidator();

    private AuthenticationContextResolver() {
    }

    public static Optional<AuthenticationContext> resolve(
            Authentication authentication
    ) {

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()) {

            return Optional.empty();
        }

        if (VALIDATOR.validate(token.getToken()).hasErrors()) {
            return Optional.empty();
        }

        Object roleClaim = token.getToken()
                .getClaims()
                .get("role");

        if (!(roleClaim instanceof String role)) {
            return Optional.empty();
        }

        try {

            return Optional.of(
                    AuthenticationRole.valueOf(role).context()
            );

        } catch (IllegalArgumentException exception) {

            return Optional.empty();
        }
    }

    public static boolean isPlatform(
            Authentication authentication
    ) {

        return hasContext(
                authentication,
                AuthenticationContext.PLATFORM
        );
    }

    public static boolean isTenant(
            Authentication authentication
    ) {

        return hasContext(
                authentication,
                AuthenticationContext.TENANT
        );
    }

    public static boolean isCustomer(
            Authentication authentication
    ) {

        return hasContext(
                authentication,
                AuthenticationContext.CUSTOMER
        );
    }

    public static boolean hasContext(
            Authentication authentication,
            AuthenticationContext expected
    ) {

        return expected != null
                && resolve(authentication)
                .filter(expected::equals)
                .isPresent();
    }
}
