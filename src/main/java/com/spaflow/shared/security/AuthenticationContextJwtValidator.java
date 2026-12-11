package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

public final class AuthenticationContextJwtValidator
        implements OAuth2TokenValidator<Jwt> {

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        if (jwt == null) {
            return invalid();
        }

        Object roleClaim = jwt.getClaims().get("role");

        if (!(roleClaim instanceof String roleValue)) {
            return invalid();
        }

        AuthenticationRole role;

        try {

            role = AuthenticationRole.valueOf(roleValue);

        } catch (IllegalArgumentException exception) {

            return invalid();
        }

        Object contextClaim =
                jwt.getClaims().get("context");

        if (!jwt.getClaims().containsKey("context")) {

            // Compatibilidade temporária com JWTs legados.
            if (role.isCustomer()) {
                return invalid();
            }

            return validateLegacy(jwt, role);
        }

        if (!(contextClaim instanceof String contextValue)) {
            return invalid();
        }

        AuthenticationContext context;

        try {

            context = AuthenticationContext.valueOf(
                    contextValue
            );

        } catch (IllegalArgumentException exception) {

            return invalid();
        }

        if (role.context() != context) {
            return invalid();
        }

        if (context == AuthenticationContext.TENANT) {

            return isValidUuid(
                    jwt.getClaims().get("tenant_id")
            )
                    ? OAuth2TokenValidatorResult.success()
                    : invalid();
        }

        if (jwt.getClaims().containsKey("tenant_id")) {
            return invalid();
        }

        return OAuth2TokenValidatorResult.success();
    }

    private OAuth2TokenValidatorResult validateLegacy(
            Jwt jwt,
            AuthenticationRole role
    ) {

        if (role.isTenant()) {

            return isValidUuid(
                    jwt.getClaims().get("tenant_id")
            )
                    ? OAuth2TokenValidatorResult.success()
                    : invalid();
        }

        if (role.isPlatform()) {

            if (!jwt.getClaims().containsKey("tenant_id")) {
                return OAuth2TokenValidatorResult.success();
            }

            return isValidUuid(
                    jwt.getClaims().get("tenant_id")
            )
                    ? OAuth2TokenValidatorResult.success()
                    : invalid();
        }

        return invalid();
    }

    private boolean isValidUuid(Object value) {

        if (!(value instanceof String text)) {
            return false;
        }

        try {

            UUID uuid = UUID.fromString(text);

            return uuid.toString().equalsIgnoreCase(text);

        } catch (IllegalArgumentException exception) {

            return false;
        }
    }

    private OAuth2TokenValidatorResult invalid() {

        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(
                        "invalid_token",
                        "Contexto de autenticação inválido.",
                        null
                )
        );
    }
}
