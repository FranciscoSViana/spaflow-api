package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.ReminderReconciliationConfigurationPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcReminderReconciliationConfigurationAdapter
        implements ReminderReconciliationConfigurationPort {

    private static final int MAX_BATCH_SIZE = 100;

    private static final String FIND_ENABLED_SQL = """
            SELECT
                p.tenant_id,
                p.channel
            FROM notification_preferences p
            INNER JOIN tenants t
                ON t.id = p.tenant_id
            WHERE p.event_type = 'BOOKING_REMINDER'
              AND p.enabled = TRUE
              AND p.reminder_offset_minutes IS NOT NULL
              AND t.status IN ('ACTIVE', 'TRIAL')
              AND EXISTS (
                  SELECT 1
                  FROM notification_templates nt
                  WHERE nt.tenant_id = p.tenant_id
                    AND nt.event_type = p.event_type
                    AND nt.channel = p.channel
                    AND nt.active = TRUE
              )
              AND (
                  CAST(? AS UUID) IS NULL
                  OR (
                      p.tenant_id,
                      p.channel
                  ) > (
                      CAST(? AS UUID),
                      CAST(? AS VARCHAR)
                  )
              )
            ORDER BY
                p.tenant_id ASC,
                p.channel ASC
            LIMIT ?
            """;

    private final JdbcTemplate jdbc;

    public JdbcReminderReconciliationConfigurationAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = Objects.requireNonNull(jdbc);
    }

    @Override
    public List<ReminderConfiguration> findEnabledAfter(
            ReminderConfiguration cursor,
            int limit
    ) {

        if (limit < 1 || limit > MAX_BATCH_SIZE) {

            throw new IllegalArgumentException(
                    "Invalid reminder configuration batch size"
            );
        }

        UUID tenantId = cursor == null
                ? null
                : cursor.tenantId();

        String channel = cursor == null
                ? null
                : cursor.channel().name();

        return jdbc.query(
                FIND_ENABLED_SQL,
                (rs, rowNum) -> new ReminderConfiguration(
                        rs.getObject(
                                "tenant_id",
                                UUID.class
                        ),
                        NotificationChannel.valueOf(
                                rs.getString("channel")
                        )
                ),
                tenantId,
                tenantId,
                channel,
                limit
        );
    }
}
