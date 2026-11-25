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
    public boolean isAdministrator(Authentication authentication) {

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !authentication.isAuthenticated()) {
            return false;
        }

        try {
            UUID userId = UUID.fromString(
                    token.getToken().getSubject()
            );

            boolean active = users.findById(userId)
                    .map(user -> user.canAuthenticate())
                    .orElse(false);

            if (!active) {
                return false;
            }

            Boolean administrator = jdbcTemplate.queryForObject(
                    """
                            SELECT EXISTS (
                                SELECT 1
                                FROM platform_administrators
                                WHERE user_id = ?
                            )
                            """,
                    Boolean.class,
                    userId
            );

            return Boolean.TRUE.equals(administrator);

        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
