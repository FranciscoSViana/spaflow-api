package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.SupportGrantRepositoryPort;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcSupportGrantRepositoryAdapter
        implements SupportGrantRepositoryPort {

    private static final String SELECT_COLUMNS = """
            SELECT
                id,
                user_id,
                tenant_id,
                granted_by,
                reason,
                expires_at,
                revoked_at,
                created_at
            FROM access_support_grants
            """;

    private static final RowMapper<SupportGrant> ROW_MAPPER =
            (rs, rowNum) -> {

                Timestamp revokedAt =
                        rs.getTimestamp("revoked_at");

                return new SupportGrant(
                        rs.getObject("id", UUID.class),
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("tenant_id", UUID.class),
                        rs.getObject("granted_by", UUID.class),
                        rs.getString("reason"),
                        rs.getTimestamp("expires_at")
                                .toInstant(),
                        revokedAt == null
                                ? null
                                : revokedAt.toInstant(),
                        rs.getTimestamp("created_at")
                                .toInstant()
                );
            };

    private final JdbcTemplate jdbc;

    public JdbcSupportGrantRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void lockBeneficiary(UUID userId) {

        jdbc.query(
                """
                        SELECT id
                        FROM users
                        WHERE id = ?
                        FOR UPDATE
                        """,
                (rs, rowNum) ->
                        rs.getObject(1, UUID.class),
                userId
        );
    }

    @Override
    public boolean isEligibleBeneficiary(
            UUID userId
    ) {

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM users u
                            JOIN platform_access_memberships m
                              ON m.user_id = u.id
                            JOIN access_roles r
                              ON r.id = m.role_id
                             AND r.tenant_id IS NULL
                            WHERE u.id = ?
                              AND u.status = 'ACTIVE'
                              AND u.email_verified_at IS NOT NULL
                              AND m.status = 'ACTIVE'
                              AND r.code <> 'PLATFORM_OWNER'
                        )
                        """,
                userId
        );
    }

    @Override
    public boolean isOperationalTenant(
            UUID tenantId
    ) {

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM tenants
                            WHERE id = ?
                              AND status IN ('ACTIVE', 'TRIAL')
                        )
                        """,
                tenantId
        );
    }

    @Override
    public boolean hasActiveGrant(
            UUID userId,
            UUID tenantId,
            Instant now
    ) {

        return exists(
                """
                        SELECT EXISTS (
                            SELECT 1
                            FROM access_support_grants
                            WHERE user_id = ?
                              AND tenant_id = ?
                              AND revoked_at IS NULL
                              AND expires_at > ?
                        )
                        """,
                userId,
                tenantId,
                Timestamp.from(now)
        );
    }

    @Override
    public void insert(SupportGrant grant) {

        jdbc.update(
                """
                        INSERT INTO access_support_grants (
                            id,
                            user_id,
                            tenant_id,
                            granted_by,
                            reason,
                            expires_at,
                            revoked_at,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, NULL, ?)
                        """,
                grant.id(),
                grant.userId(),
                grant.tenantId(),
                grant.grantedBy(),
                grant.reason(),
                Timestamp.from(grant.expiresAt()),
                Timestamp.from(grant.createdAt())
        );
    }

    @Override
    public Optional<SupportGrant> findById(
            UUID grantId
    ) {

        return jdbc.query(
                SELECT_COLUMNS + """
                        WHERE id = ?
                        """,
                ROW_MAPPER,
                grantId
        ).stream().findFirst();
    }

    @Override
    public List<SupportGrant> findAll(
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            Instant now,
            int page,
            int size
    ) {

        Filter filter = buildFilter(
                userId,
                tenantId,
                status,
                now
        );

        List<Object> arguments =
                new ArrayList<>(filter.arguments());

        arguments.add(size);

        arguments.add((long) page * size);

        return jdbc.query(
                SELECT_COLUMNS
                        + filter.sql()
                        + """
                        ORDER BY created_at DESC, id DESC
                        LIMIT ?
                        OFFSET ?
                        """,
                ROW_MAPPER,
                arguments.toArray()
        );
    }

    @Override
    public long count(
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            Instant now
    ) {

        Filter filter = buildFilter(
                userId,
                tenantId,
                status,
                now
        );

        Long total = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grants
                        """
                        + filter.sql(),
                Long.class,
                filter.arguments().toArray()
        );

        return total == null ? 0L : total;
    }

    @Override
    public boolean revoke(
            UUID grantId,
            Instant revokedAt
    ) {

        int updated = jdbc.update(
                """
                        UPDATE access_support_grants
                        SET revoked_at = ?
                        WHERE id = ?
                          AND revoked_at IS NULL
                          AND expires_at > ?
                        """,
                Timestamp.from(revokedAt),
                grantId,
                Timestamp.from(revokedAt)
        );

        return updated == 1;
    }

    @Override
    public void audit(
            UUID actorId,
            SupportGrant grant,
            String action
    ) {

        jdbc.update(
                """
                        INSERT INTO access_audit_events (
                            id,
                            actor_user_id,
                            target_user_id,
                            tenant_id,
                            action,
                            details,
                            created_at
                        )
                        VALUES (
                            ?,
                            ?,
                            ?,
                            ?,
                            ?,
                            jsonb_build_object(
                                'grantId', CAST(? AS text),
                                'expiresAt', CAST(? AS text)
                            ),
                            now()
                        )
                        """,
                UUID.randomUUID(),
                actorId,
                grant.userId(),
                grant.tenantId(),
                action,
                grant.id().toString(),
                grant.expiresAt().toString()
        );
    }

    private Filter buildFilter(
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            Instant now
    ) {

        StringBuilder sql =
                new StringBuilder(" WHERE 1 = 1 ");

        List<Object> arguments = new ArrayList<>();

        if (userId != null) {

            sql.append(" AND user_id = ? ");

            arguments.add(userId);
        }

        if (tenantId != null) {

            sql.append(" AND tenant_id = ? ");

            arguments.add(tenantId);
        }

        if (status != null) {

            switch (status) {

                case ACTIVE -> {

                    sql.append("""
                            AND revoked_at IS NULL
                            AND expires_at > ?
                            """);

                    arguments.add(
                            Timestamp.from(now)
                    );
                }

                case EXPIRED -> {

                    sql.append("""
                            AND revoked_at IS NULL
                            AND expires_at <= ?
                            """);

                    arguments.add(
                            Timestamp.from(now)
                    );
                }

                case REVOKED -> sql.append("""
                        AND revoked_at IS NOT NULL
                        """);
            }
        }

        sql.append(" ");

        return new Filter(
                sql.toString(),
                List.copyOf(arguments)
        );
    }

    private boolean exists(
            String sql,
            Object... arguments
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        sql,
                        Boolean.class,
                        arguments
                )
        );
    }

    private record Filter(
            String sql,
            List<Object> arguments
    ) {
    }
}
