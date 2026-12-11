package com.spaflow.shared.security;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public final class SpaFlowJwtClaimsValidator
        implements OAuth2TokenValidator<Jwt> {

    private static final Duration MAXIMUM_TOKEN_TTL =
            Duration.ofMinutes(15);

    private static final Duration MAXIMUM_CLOCK_SKEW =
            Duration.ofSeconds(60);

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

    private final Clock clock;

    public SpaFlowJwtClaimsValidator() {

        this(Clock.systemUTC());
    }

    public SpaFlowJwtClaimsValidator(Clock clock) {

        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        if (jwt == null) {

            return invalid("Token inválido.");
        }

        if (!isValidUuid(jwt.getClaims().get("sub"))) {

            return invalid("Subject inválido.");
        }

        OAuth2TokenValidatorResult temporalResult =
                validateTemporalClaims(jwt);

        if (temporalResult.hasErrors()) {

            return temporalResult;
        }

        Object roleClaim = jwt.getClaims().get("role");

        if (!(roleClaim instanceof String role)) {

            return invalid("Papel inválido.");
        }

        boolean tenantRole = TENANT_ROLES.contains(role);

        boolean platformRole = PLATFORM_ROLES.contains(role);

        boolean customerRole = "CUSTOMER".equals(role);

        if (!tenantRole && !platformRole && !customerRole) {

            return invalid("Papel não reconhecido.");
        }

        Object tenantClaim =
                jwt.getClaims().get("tenant_id");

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

        if (customerRole) {

            if (!"CUSTOMER".equals(
                    jwt.getClaims().get("context")
            )) {

                return invalid(
                        "Contexto do cliente inválido."
                );
            }

            if (jwt.getClaims().containsKey("tenant_id")) {

                return invalid(
                        "Cliente global não pode possuir "
                                + "tenant no token."
                );
            }
        }

        return OAuth2TokenValidatorResult.success();
    }

    private OAuth2TokenValidatorResult validateTemporalClaims(
            Jwt jwt
    ) {

        Instant issuedAt;
        Instant expiresAt;
        Instant notBefore;

        try {

            issuedAt = jwt.getIssuedAt();

            expiresAt = jwt.getExpiresAt();

            notBefore = jwt.getNotBefore();

        } catch (RuntimeException exception) {

            return invalid("Claims temporais inválidos.");
        }

        if (expiresAt == null) {

            return invalid("Expiração obrigatória.");
        }

        if (issuedAt == null) {

            return invalid("Data de emissão obrigatória.");
        }

        if (!expiresAt.isAfter(issuedAt)) {

            return invalid(
                    "Expiração deve ser posterior à emissão."
            );
        }

        Duration tokenLifetime =
                Duration.between(issuedAt, expiresAt);

        if (tokenLifetime.compareTo(MAXIMUM_TOKEN_TTL) > 0) {

            return invalid(
                    "Duração máxima do token excedida."
            );
        }

        Instant now = clock.instant();

        Instant latestAcceptedInstant =
                now.plus(MAXIMUM_CLOCK_SKEW);

        if (issuedAt.isAfter(latestAcceptedInstant)) {

            return invalid(
                    "Data de emissão futura inválida."
            );
        }

        if (!expiresAt.isAfter(
                now.minus(MAXIMUM_CLOCK_SKEW)
        )) {

            return invalid("Token expirado.");
        }

        if (notBefore != null) {

            if (!notBefore.isBefore(expiresAt)) {

                return invalid(
                        "Início de validade incompatível "
                                + "com a expiração."
                );
            }

            if (notBefore.isAfter(latestAcceptedInstant)) {

                return invalid(
                        "Token ainda não está válido."
                );
            }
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

    private OAuth2TokenValidatorResult invalid(
            String description
    ) {

        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(
                        "invalid_token",
                        description,
                        null
                )
        );
    }
}
