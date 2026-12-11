package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.UserAccessTokenRevocationPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcUserAccessTokenRevocationAdapter
        implements UserAccessTokenRevocationPort {

    private final JdbcTemplate jdbc;

    public JdbcUserAccessTokenRevocationAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public Optional<Instant> findRevokedBefore(
            UUID userId
    ) {

        Objects.requireNonNull(userId);

        return jdbc.query(
                        """
                                SELECT access_tokens_revoked_before
                                FROM users
                                WHERE id = ?
                                """,
                        (rs, rowNum) -> {

                            Timestamp timestamp =
                                    rs.getTimestamp(
                                            "access_tokens_revoked_before"
                                    );

                            return timestamp == null
                                    ? null
                                    : timestamp.toInstant();
                        },
                        userId
                )
                .stream()
                .filter(Objects::nonNull)
                .findFirst();
    }
}
