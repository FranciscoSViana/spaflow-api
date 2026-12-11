package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.GlobalSessionRevocationPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcGlobalSessionRevocationAdapter
        implements GlobalSessionRevocationPort {

    private final JdbcTemplate jdbc;

    public JdbcGlobalSessionRevocationAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public int revokeAll(
            UUID userId,
            Instant revokedAt
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(revokedAt);

        List<UUID> familyIds = jdbc.query(
                """
                        SELECT id
                        FROM refresh_session_families
                        WHERE user_id = ?
                          AND revoked_at IS NULL
                        ORDER BY id
                        FOR UPDATE
                        """,
                (rs, rowNum) ->
                        rs.getObject("id", UUID.class),
                userId
        );

        Timestamp timestamp = Timestamp.from(revokedAt);

        int revokedFamilies = 0;

        for (UUID familyId : familyIds) {

            revokedFamilies += jdbc.update(
                    """
                            UPDATE refresh_session_families
                            SET revoked_at = ?,
                                revocation_reason = 'LOGOUT'
                            WHERE id = ?
                              AND user_id = ?
                              AND revoked_at IS NULL
                            """,
                    timestamp,
                    familyId,
                    userId
            );

            jdbc.update(
                    """
                            UPDATE refresh_sessions
                            SET revoked_at = ?
                            WHERE family_id = ?
                              AND user_id = ?
                              AND revoked_at IS NULL
                            """,
                    timestamp,
                    familyId,
                    userId
            );
        }

        return revokedFamilies;
    }
}
