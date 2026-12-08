package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationAttemptRepositoryPort;
import com.spaflow.notification.domain.model.NotificationAttempt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.validatePagination;

@Repository
public class JdbcNotificationAttemptRepositoryAdapter implements NotificationAttemptRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcNotificationAttemptRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public List<NotificationAttempt> findByNotificationId(
            UUID tenantId,
            UUID notificationId,
            int limit,
            long offset
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);

        validatePagination(limit, offset);

        return jdbc.query("""
                        SELECT *
                          FROM notification_attempts
                         WHERE tenant_id = ?
                           AND notification_id = ?
                         ORDER BY attempt_number DESC
                         LIMIT ?
                        OFFSET ?
                        """,
                NotificationJdbcMapper::attempt,
                tenantId,
                notificationId,
                limit,
                offset
        );
    }
}
