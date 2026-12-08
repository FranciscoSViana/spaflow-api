package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationAdminAuditPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcNotificationAdminAuditAdapter
        implements NotificationAdminAuditPort {

    private static final String INSERT_SQL = """
            INSERT INTO notification_admin_audit
            (
                id,
                tenant_id,
                actor_id,
                resource_id,
                action,
                event_type,
                channel,
                resource_version,
                enabled,
                occurred_at
            )
            VALUES (
                ?, ?, ?, ?, ?, ?, ?, ?, ?,
                clock_timestamp()
            )
            """;

    private final JdbcTemplate jdbc;

    public JdbcNotificationAdminAuditAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public void record(AuditEntry entry) {

        Objects.requireNonNull(entry);

        int affected = jdbc.update(
                INSERT_SQL,
                UUID.randomUUID(),
                entry.tenantId(),
                entry.actorId(),
                entry.resourceId(),
                entry.action().name(),
                entry.eventType().name(),
                entry.channel().name(),
                entry.resourceVersion(),
                entry.enabled()
        );

        if (affected != 1) {

            throw new IllegalStateException(
                    "Notification audit persistence failed"
            );
        }
    }
}
