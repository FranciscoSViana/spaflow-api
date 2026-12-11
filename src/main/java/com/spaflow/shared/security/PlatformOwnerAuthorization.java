package com.spaflow.shared.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.UUID;

public final class PlatformOwnerAuthorization {

    private PlatformOwnerAuthorization() {
    }

    public static boolean isOwner(
            Authentication authentication,
            JdbcTemplate jdbc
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

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM platform_access_memberships m
                                    JOIN access_roles r
                                      ON r.id = m.role_id
                                     AND r.tenant_id IS NULL
                                    JOIN users u
                                      ON u.id = m.user_id
                                    WHERE m.user_id = ?
                                      AND m.status = 'ACTIVE'
                                      AND r.code = 'PLATFORM_OWNER'
                                      AND u.status = 'ACTIVE'
                                      AND u.email_verified_at IS NOT NULL
                                )
                                """,
                        Boolean.class,
                        userId
                )
        );
    }
}
