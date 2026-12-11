package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.UserAccessTokenRevocationPort;
import org.springframework.dao.DataAccessException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public final class UserAccessTokenRevocationValidator
        implements OAuth2TokenValidator<Jwt> {

    private final UserAccessTokenRevocationPort revocations;

    public UserAccessTokenRevocationValidator(
            UserAccessTokenRevocationPort revocations
    ) {

        this.revocations =
                Objects.requireNonNull(revocations);
    }

    @Override
    public OAuth2TokenValidatorResult validate(Jwt jwt) {

        if (jwt == null) {

            return invalid();
        }

        UUID userId;

        Instant issuedAt;

        try {

            userId = UUID.fromString(jwt.getSubject());

            issuedAt = jwt.getIssuedAt();

        } catch (RuntimeException exception) {

            return invalid();
        }

        if (issuedAt == null) {

            return invalid();
        }

        try {

            Optional<Instant> revokedBefore =
                    revocations.findRevokedBefore(userId);

            if (revokedBefore.isPresent()
                    && !issuedAt.isAfter(
                    revokedBefore.orElseThrow()
            )) {

                return invalid();
            }

            return OAuth2TokenValidatorResult.success();

        } catch (DataAccessException exception) {

            // Fail closed: indisponibilidade do banco
            // não autoriza um token potencialmente revogado.

            return invalid();
        }
    }

    private OAuth2TokenValidatorResult invalid() {

        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(
                        "invalid_token",
                        "Sessão inválida.",
                        null
                )
        );
    }
}
