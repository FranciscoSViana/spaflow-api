package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.UserRepositoryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service("platformAuthorization")
public class PlatformAuthorizationService {

    private final JdbcTemplate jdbcTemplate;
    private final UserRepositoryPort users;

    public PlatformAuthorizationService(
            JdbcTemplate jdbcTemplate,
            UserRepositoryPort users
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public boolean isAdministrator(
            Authentication authentication
    ) {

        if (!AuthenticationContextResolver
                .isPlatform(authentication)) {
            return false;
        }

        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return false;
        }

        UUID userId;

        try {
            userId = UUID.fromString(
                    token.getToken().getSubject()
            );
        } catch (IllegalArgumentException
                 | NullPointerException exception) {
            return false;
        }

        boolean active = users.findById(userId)
                .map(user ->
                        user.canAuthenticate()
                                && user.emailVerifiedAt() != null
                )
                .orElse(false);

        return active
                && PlatformOwnerAuthorization.isOwner(
                authentication,
                jdbcTemplate
        );
    }
}
