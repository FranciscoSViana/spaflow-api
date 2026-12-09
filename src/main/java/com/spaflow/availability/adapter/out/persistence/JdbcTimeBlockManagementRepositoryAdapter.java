package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.TimeBlockManagementRepositoryPort;
import com.spaflow.availability.domain.model.TimeBlock;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTimeBlockManagementRepositoryAdapter
        implements TimeBlockManagementRepositoryPort {

    private static final String SELECT_BY_ID = """
            SELECT
                id,
                tenant_id,
                professional_id,
                starts_at,
                ends_at,
                reason,
                cancelled_at,
                cancelled_by
            FROM availability_blocks
            WHERE tenant_id = ?
              AND id = ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcTimeBlockManagementRepositoryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TimeBlock> findById(
            UUID tenantId,
            UUID blockId
    ) {

        return jdbc.query(
                SELECT_BY_ID,
                this::map,
                tenantId,
                blockId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<TimeBlock> findByIdForUpdate(
            UUID tenantId,
            UUID blockId
    ) {

        return jdbc.query(
                SELECT_BY_ID + " FOR UPDATE",
                this::map,
                tenantId,
                blockId
        ).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean update(TimeBlock block) {

        int affectedRows = jdbc.update(
                """
                        UPDATE availability_blocks
                        SET starts_at = ?,
                            ends_at = ?,
                            reason = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND professional_id
                              IS NOT DISTINCT FROM CAST(? AS UUID)
                          AND cancelled_at IS NULL
                        """,
                Timestamp.from(block.start()),
                Timestamp.from(block.end()),
                block.reason(),
                block.tenantId(),
                block.id(),
                block.professionalId()
        );

        return affectedRows == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean cancel(
            UUID tenantId,
            UUID blockId,
            Instant cancelledAt,
            UUID cancelledBy
    ) {

        int affectedRows = jdbc.update(
                """
                        UPDATE availability_blocks
                        SET cancelled_at = ?,
                            cancelled_by = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND cancelled_at IS NULL
                        """,
                Timestamp.from(cancelledAt),
                cancelledBy,
                tenantId,
                blockId
        );

        return affectedRows == 1;
    }

    private TimeBlock map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        Timestamp cancelledAt =
                rs.getTimestamp("cancelled_at");

        return new TimeBlock(
                rs.getObject("id", UUID.class),
                rs.getObject("tenant_id", UUID.class),
                rs.getObject("professional_id", UUID.class),
                rs.getTimestamp("starts_at").toInstant(),
                rs.getTimestamp("ends_at").toInstant(),
                rs.getString("reason"),
                cancelledAt == null
                        ? null
                        : cancelledAt.toInstant(),
                rs.getObject("cancelled_by", UUID.class)
        );
    }
}
