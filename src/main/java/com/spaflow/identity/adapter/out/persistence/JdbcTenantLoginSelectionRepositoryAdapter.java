package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.TenantLoginSelectionRepositoryPort;
import com.spaflow.identity.domain.model.TenantLoginSelection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcTenantLoginSelectionRepositoryAdapter
        implements TenantLoginSelectionRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcTenantLoginSelectionRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(
            TenantLoginSelection selection
    ) {

        jdbc.update(
                """
                        INSERT INTO tenant_login_selections (
                            id,
                            user_id,
                            token_hash,
                            credential_fingerprint,
                            created_at,
                            expires_at,
                            consumed_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                selection.id(),
                selection.userId(),
                selection.tokenHash(),
                selection.credentialFingerprint(),
                Timestamp.from(selection.createdAt()),
                Timestamp.from(selection.expiresAt()),
                selection.consumedAt() == null
                        ? null
                        : Timestamp.from(selection.consumedAt())
        );

        for (UUID tenantId : selection.tenantIds()) {

            jdbc.update(
                    """
                            INSERT INTO tenant_login_selection_options (
                                selection_id,
                                tenant_id
                            )
                            VALUES (?, ?)
                            """,
                    selection.id(),
                    tenantId
            );
        }
    }

    @Override
    public Optional<TenantLoginSelection> findByTokenHashForUpdate(
            String tokenHash
    ) {

        var rows = jdbc.query(
                """
                        SELECT
                            id,
                            user_id,
                            token_hash,
                            credential_fingerprint,
                            created_at,
                            expires_at,
                            consumed_at
                        FROM tenant_login_selections
                        WHERE token_hash = ?
                        FOR UPDATE
                        """,
                (rs, rowNum) -> {

                    Timestamp consumed =
                            rs.getTimestamp("consumed_at");

                    return new SelectionRow(
                            rs.getObject("id", UUID.class),
                            rs.getObject("user_id", UUID.class),
                            rs.getString("token_hash"),
                            rs.getString("credential_fingerprint"),
                            rs.getTimestamp("created_at")
                                    .toInstant(),
                            rs.getTimestamp("expires_at")
                                    .toInstant(),
                            consumed == null
                                    ? null
                                    : consumed.toInstant()
                    );
                },
                tokenHash
        );

        if (rows.isEmpty()) {

            return Optional.empty();
        }

        SelectionRow row = rows.getFirst();

        var tenantIds = jdbc.query(
                """
                        SELECT tenant_id
                        FROM tenant_login_selection_options
                        WHERE selection_id = ?
                        """,
                (rs, rowNum) ->
                        rs.getObject(
                                "tenant_id",
                                UUID.class
                        ),
                row.id()
        );

        return Optional.of(
                new TenantLoginSelection(
                        row.id(),
                        row.userId(),
                        row.tokenHash(),
                        row.credentialFingerprint(),
                        new HashSet<>(tenantIds),
                        row.createdAt(),
                        row.expiresAt(),
                        row.consumedAt()
                )
        );
    }

    @Override
    public boolean consume(
            UUID selectionId,
            Instant consumedAt
    ) {

        int affected = jdbc.update(
                """
                        UPDATE tenant_login_selections
                        SET consumed_at = ?
                        WHERE id = ?
                          AND consumed_at IS NULL
                          AND created_at <= ?
                          AND expires_at > ?
                        """,
                Timestamp.from(consumedAt),
                selectionId,
                Timestamp.from(consumedAt),
                Timestamp.from(consumedAt)
        );

        return affected == 1;
    }

    private record SelectionRow(
            UUID id,
            UUID userId,
            String tokenHash,
            String credentialFingerprint,
            Instant createdAt,
            Instant expiresAt,
            Instant consumedAt
    ) {
    }
}
