package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.application.port.out.SupportGrantRepositoryPort;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

@Repository
public class JdbcSupportGrantRepositoryAdapter
        implements SupportGrantRepositoryPort {

    private static final String SELECT_COLUMNS = """
            SELECT
                g.id,
                g.user_id,
                g.tenant_id,
                g.granted_by,
                g.reason,
                g.expires_at,
                g.revoked_at,
                g.created_at,
                ARRAY(
                    SELECT gp.permission_code
                    FROM access_support_grant_permissions gp
                    WHERE gp.grant_id = g.id
                    ORDER BY gp.permission_code
                ) AS permission_codes
            FROM access_support_grants g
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
                                .toInstant(),
                        readPermissionCodes(rs)
                );
            };

    private final JdbcTemplate jdbc;

    public JdbcSupportGrantRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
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
    public List<SupportGrantPermission>
    findAllowedPermissions() {

        return jdbc.query(
                """
                        SELECT
                            p.code,
                            p.description
                        
                        FROM access_support_allowed_permissions ap
                        
                        JOIN access_permissions p
                          ON p.code = ap.permission_code
                        
                        WHERE ap.enabled = TRUE
                          AND p.scope = 'TENANT'
                        
                        ORDER BY p.code
                        """,
                (rs, rowNum) ->
                        new SupportGrantPermission(
                                rs.getString("code"),
                                rs.getString("description")
                        )
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockAndValidateAllowedPermissions(
            List<String> permissionCodes
    ) {

        if (permissionCodes == null
                || permissionCodes.isEmpty()
                || permissionCodes.size() > 50) {

            return false;
        }

        if (permissionCodes.stream()
                .anyMatch(code ->
                        code == null || code.isBlank()
                )) {

            return false;
        }

        if (new HashSet<>(permissionCodes).size()
                != permissionCodes.size()) {

            return false;
        }

        List<String> orderedCodes =
                permissionCodes.stream()
                        .sorted()
                        .toList();

        String placeholders = String.join(
                ", ",
                java.util.Collections.nCopies(
                        orderedCodes.size(),
                        "?"
                )
        );

        String sql = """
                SELECT ap.permission_code
                
                FROM access_support_allowed_permissions ap
                
                JOIN access_permissions p
                  ON p.code = ap.permission_code
                
                WHERE ap.enabled = TRUE
                  AND p.scope = 'TENANT'
                  AND ap.permission_code IN (%s)
                
                ORDER BY ap.permission_code
                
                FOR SHARE OF ap, p
                """.formatted(placeholders);

        List<String> lockedCodes = jdbc.query(
                sql,
                (rs, rowNum) ->
                        rs.getString("permission_code"),
                orderedCodes.toArray()
        );

        return lockedCodes.equals(orderedCodes);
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
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(SupportGrant grant) {

        if (grant.permissionCodes().isEmpty()) {

            throw new IllegalArgumentException(
                    "Uma concessão exige pelo menos uma permissão"
            );
        }

        if (grant.revokedAt() != null) {

            throw new IllegalArgumentException(
                    "Uma nova concessão não pode estar revogada"
            );
        }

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

        jdbc.batchUpdate(
                """
                        INSERT INTO access_support_grant_permissions (
                            grant_id,
                            permission_code
                        )
                        VALUES (?, ?)
                        """,
                grant.permissionCodes(),
                grant.permissionCodes().size(),
                (statement, permissionCode) -> {

                    statement.setObject(
                            1,
                            grant.id()
                    );

                    statement.setString(
                            2,
                            permissionCode
                    );
                }
        );
    }

    @Override
    public Optional<SupportGrant> findById(
            UUID grantId
    ) {

        return jdbc.query(
                SELECT_COLUMNS + """
                        WHERE g.id = ?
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
                new ArrayList<>(
                        filter.arguments()
                );

        arguments.add(size);

        arguments.add((long) page * size);

        return jdbc.query(
                SELECT_COLUMNS
                        + filter.sql()
                        + """
                        ORDER BY
                            g.created_at DESC,
                            g.id DESC
                        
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
                        FROM access_support_grants g
                        """
                        + filter.sql(),
                Long.class,
                filter.arguments().toArray()
        );

        return total == null ? 0L : total;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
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
    @Transactional(propagation = Propagation.MANDATORY)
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
                                'grantId',
                                CAST(? AS text),
                        
                                'expiresAt',
                                CAST(? AS text),
                        
                                'permissionCodes',
                                COALESCE(
                                    (
                                        SELECT jsonb_agg(
                                            gp.permission_code
                                            ORDER BY gp.permission_code
                                        )
                                        FROM
                                            access_support_grant_permissions gp
                                        WHERE gp.grant_id = ?
                                    ),
                                    '[]'::jsonb
                                )
                            ),
                        
                            clock_timestamp()
                        )
                        """,
                UUID.randomUUID(),
                actorId,
                grant.userId(),
                grant.tenantId(),
                action,
                grant.id().toString(),
                grant.expiresAt().toString(),
                grant.id()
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

        List<Object> arguments =
                new ArrayList<>();

        if (userId != null) {

            sql.append(
                    " AND g.user_id = ? "
            );

            arguments.add(userId);
        }

        if (tenantId != null) {

            sql.append(
                    " AND g.tenant_id = ? "
            );

            arguments.add(tenantId);
        }

        if (status != null) {

            switch (status) {

                case ACTIVE -> {

                    sql.append("""
                            AND g.revoked_at IS NULL
                            AND g.expires_at > ?
                            """);

                    arguments.add(
                            Timestamp.from(now)
                    );
                }

                case EXPIRED -> {

                    sql.append("""
                            AND g.revoked_at IS NULL
                            AND g.expires_at <= ?
                            """);

                    arguments.add(
                            Timestamp.from(now)
                    );
                }

                case REVOKED -> {

                    sql.append("""
                            AND g.revoked_at IS NOT NULL
                            """);
                }
            }
        }

        return new Filter(
                sql.toString(),
                List.copyOf(arguments)
        );
    }

    private static List<String> readPermissionCodes(
            ResultSet resultSet
    ) throws SQLException {

        Array sqlArray =
                resultSet.getArray(
                        "permission_codes"
                );

        if (sqlArray == null) {

            return List.of();
        }

        try {

            Object[] values =
                    (Object[]) sqlArray.getArray();

            return Arrays.stream(values)
                    .map(String.class::cast)
                    .toList();

        } finally {

            sqlArray.free();
        }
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
