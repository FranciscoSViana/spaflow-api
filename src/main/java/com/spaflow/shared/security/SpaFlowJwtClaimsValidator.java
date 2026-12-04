package com.spaflow.shared.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.Set;
import java.util.UUID;

public final class SpaFlowJwtClaimsValidator implements OAuth2TokenValidator<Jwt> {

    private static final Set<String> TENANT_ROLES = Set.of(
            "TENANT_OWNER",
            "TENANT_ADMIN",
            "TENANT_MANAGER",
            "TENANT_STAFF"
    );

    private static final Set<String> PLATFORM_ROLES = Set.of(
            "PLATFORM_OWNER",
            "PLATFORM_ADMIN",
            "PLATFORM_SUPPORT",
            "PLATFORM_AUDITOR"
    );

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        if (jwt == null) {
            return invalid("Token inválido.");
        }

        if (!isValidUuid(jwt.getClaims().get("sub"))) {
            return invalid("Subject inválido.");
        }

        if (jwt.getExpiresAt() == null) {
            return invalid("Expiração obrigatória.");
        }

        Object roleClaim = jwt.getClaims().get("role");

        if (!(roleClaim instanceof String role)) {
            return invalid("Papel inválido.");
        }

        boolean tenantRole = TENANT_ROLES.contains(role);
        boolean platformRole = PLATFORM_ROLES.contains(role);

        if (!tenantRole && !platformRole) {
            return invalid("Papel não reconhecido.");
        }

        Object tenantClaim = jwt.getClaims().get("tenant_id");

        if (tenantRole && !isValidUuid(tenantClaim)) {
            return invalid(
                    "Identificação do estabelecimento inválida."
            );
        }

        if (platformRole
                && jwt.getClaims().containsKey("tenant_id")
                && !isValidUuid(tenantClaim)) {

            return invalid(
                    "Contexto do estabelecimento inválido."
            );
        }

        return OAuth2TokenValidatorResult.success();
    }

    private boolean isValidUuid(Object value) {

        if (!(value instanceof String text)
                || text.length() != 36) {
            return false;
        }

        try {

            UUID uuid = UUID.fromString(text);

            return uuid.toString().equalsIgnoreCase(text);

        } catch (IllegalArgumentException exception) {

            return false;
        }
    }

    private OAuth2TokenValidatorResult invalid(String description) {

        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(
                        "invalid_token",
                        description,
                        null
                )
        );
    }
}
