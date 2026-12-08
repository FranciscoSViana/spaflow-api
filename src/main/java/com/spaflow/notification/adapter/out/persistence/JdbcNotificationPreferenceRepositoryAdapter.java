package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationPreferenceRepositoryPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.timestamp;

@Repository
public class JdbcNotificationPreferenceRepositoryAdapter implements NotificationPreferenceRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcNotificationPreferenceRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(
            NotificationPreference preference
    ) {

        Objects.requireNonNull(preference);

        jdbc.update("""
                        INSERT INTO notification_preferences (
                            id,
                            tenant_id,
                            event_type,
                            channel,
                            enabled,
                            reminder_offset_minutes,
                            version,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                preference.id(),
                preference.tenantId(),
                preference.eventType().name(),
                preference.channel().name(),
                preference.enabled(),
                preference.reminderOffsetMinutes(),
                preference.version(),
                timestamp(preference.createdAt()),
                timestamp(preference.updatedAt())
        );
    }

    @Override
    public Optional<NotificationPreference> findById(
            UUID tenantId,
            UUID preferenceId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(preferenceId);

        return jdbc.query("""
                        SELECT *
                          FROM notification_preferences
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                NotificationJdbcMapper::preference,
                tenantId,
                preferenceId
        ).stream().findFirst();
    }

    @Override
    public Optional<NotificationPreference>
    findByEventAndChannel(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);

        return jdbc.query("""
                        SELECT *
                          FROM notification_preferences
                         WHERE tenant_id = ?
                           AND event_type = ?
                           AND channel = ?
                        """,
                NotificationJdbcMapper::preference,
                tenantId,
                eventType.name(),
                channel.name()
        ).stream().findFirst();
    }

    @Override
    public List<NotificationPreference> findAll(
            UUID tenantId
    ) {

        Objects.requireNonNull(tenantId);

        return jdbc.query("""
                        SELECT *
                          FROM notification_preferences
                         WHERE tenant_id = ?
                         ORDER BY event_type, channel
                        """,
                NotificationJdbcMapper::preference,
                tenantId
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean update(
            NotificationPreference preference,
            long expectedVersion
    ) {

        Objects.requireNonNull(preference);

        if (expectedVersion < 0
                || preference.version()
                != Math.incrementExact(expectedVersion)) {

            throw new IllegalArgumentException(
                    "Invalid notification preference version"
            );
        }

        return jdbc.update("""
                        UPDATE notification_preferences
                           SET enabled = ?,
                               reminder_offset_minutes = ?,
                               version = ?,
                               updated_at = ?
                         WHERE tenant_id = ?
                           AND id = ?
                           AND event_type = ?
                           AND channel = ?
                           AND version = ?
                           AND updated_at <= ?
                        """,
                preference.enabled(),
                preference.reminderOffsetMinutes(),
                preference.version(),
                timestamp(preference.updatedAt()),
                preference.tenantId(),
                preference.id(),
                preference.eventType().name(),
                preference.channel().name(),
                expectedVersion,
                timestamp(preference.updatedAt())
        ) == 1;
    }
}
