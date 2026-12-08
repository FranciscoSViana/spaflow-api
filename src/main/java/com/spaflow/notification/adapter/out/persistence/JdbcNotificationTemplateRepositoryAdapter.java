package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationTemplateRepositoryPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.timestamp;
import static com.spaflow.notification.adapter.out.persistence.NotificationJdbcMapper.validatePagination;

@Repository
public class JdbcNotificationTemplateRepositoryAdapter implements NotificationTemplateRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcNotificationTemplateRepositoryAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(
            NotificationTemplate template
    ) {

        Objects.requireNonNull(template);

        jdbc.update("""
                        INSERT INTO notification_templates (
                            id,
                            tenant_id,
                            event_type,
                            channel,
                            template_version,
                            subject,
                            body,
                            active,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                template.id(),
                template.tenantId(),
                template.eventType().name(),
                template.channel().name(),
                template.templateVersion(),
                template.subject(),
                template.body(),
                template.active(),
                timestamp(template.createdAt()),
                timestamp(template.updatedAt())
        );
    }

    @Override
    public Optional<NotificationTemplate> findById(
            UUID tenantId,
            UUID templateId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(templateId);

        return jdbc.query("""
                        SELECT *
                          FROM notification_templates
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                NotificationJdbcMapper::template,
                tenantId,
                templateId
        ).stream().findFirst();
    }

    @Override
    public Optional<NotificationTemplate> findActive(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        validateScope(tenantId, eventType, channel);

        return jdbc.query("""
                        SELECT *
                          FROM notification_templates
                         WHERE tenant_id = ?
                           AND event_type = ?
                           AND channel = ?
                           AND active = TRUE
                        """,
                NotificationJdbcMapper::template,
                tenantId,
                eventType.name(),
                channel.name()
        ).stream().findFirst();
    }

    @Override
    public Optional<NotificationTemplate> findLatest(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        validateScope(tenantId, eventType, channel);

        return jdbc.query("""
                        SELECT *
                          FROM notification_templates
                         WHERE tenant_id = ?
                           AND event_type = ?
                           AND channel = ?
                         ORDER BY template_version DESC
                         LIMIT 1
                        """,
                NotificationJdbcMapper::template,
                tenantId,
                eventType.name(),
                channel.name()
        ).stream().findFirst();
    }

    @Override
    public List<NotificationTemplate> findVersions(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            int limit,
            long offset
    ) {

        validateScope(tenantId, eventType, channel);

        validatePagination(limit, offset);

        return jdbc.query("""
                        SELECT *
                          FROM notification_templates
                         WHERE tenant_id = ?
                           AND event_type = ?
                           AND channel = ?
                         ORDER BY template_version DESC
                         LIMIT ?
                        OFFSET ?
                        """,
                NotificationJdbcMapper::template,
                tenantId,
                eventType.name(),
                channel.name(),
                limit,
                offset
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean updateActiveStatus(
            NotificationTemplate template
    ) {

        Objects.requireNonNull(template);

        return jdbc.update("""
                        UPDATE notification_templates
                           SET active = ?,
                               updated_at = ?
                         WHERE tenant_id = ?
                           AND id = ?
                           AND event_type = ?
                           AND channel = ?
                           AND template_version = ?
                           AND updated_at <= ?
                        """,
                template.active(),
                timestamp(template.updatedAt()),
                template.tenantId(),
                template.id(),
                template.eventType().name(),
                template.channel().name(),
                template.templateVersion(),
                timestamp(template.updatedAt())
        ) == 1;
    }

    private void validateScope(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);
    }
}
