package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.model.NotificationPage;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.application.port.out.NotificationTemplateRepositoryPort;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;
import com.spaflow.notification.domain.service.NotificationTemplateRenderer;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class NotificationTemplateApplicationService
        implements NotificationTemplateUseCase {

    private final NotificationTemplateRepositoryPort repository;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    private final NotificationTemplateRenderer renderer =
            new NotificationTemplateRenderer();

    public NotificationTemplateApplicationService(
            NotificationTemplateRepositoryPort repository,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime
    ) {

        this.repository =
                Objects.requireNonNull(repository);

        this.lock =
                Objects.requireNonNull(lock);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    public NotificationTemplate createVersion(
            CreateTemplateCommand command
    ) {

        Objects.requireNonNull(command);
        Objects.requireNonNull(command.tenantId());
        Objects.requireNonNull(command.eventType());
        Objects.requireNonNull(command.channel());

        renderer.validate(
                command.eventType(),
                command.subject(),
                command.body()
        );

        lock.lock(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        var latest = repository.findLatest(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        Instant now = databaseTime.now();

        NotificationTemplate created;

        if (latest.isPresent()) {

            created = latest.get().nextVersion(
                    command.subject(),
                    command.body(),
                    now
            );

        } else {

            created = NotificationTemplate.create(
                    command.tenantId(),
                    command.eventType(),
                    command.channel(),
                    1,
                    command.subject(),
                    command.body(),
                    now
            );
        }

        repository.insert(created);

        return created;
    }

    @Override
    public NotificationTemplate activate(
            UUID tenantId,
            UUID templateId
    ) {

        NotificationTemplate current =
                lockAndReload(
                        tenantId,
                        templateId
                );

        if (current.active()) {

            return current;
        }

        renderer.validate(
                current.eventType(),
                current.subject(),
                current.body()
        );

        Instant now = databaseTime.now();

        repository.findActive(
                tenantId,
                current.eventType(),
                current.channel()
        ).ifPresent(previous -> {

            NotificationTemplate deactivated =
                    previous.deactivate(now);

            persistStatus(deactivated);
        });

        NotificationTemplate activated =
                current.activate(now);

        persistStatus(activated);

        return activated;
    }

    @Override
    public NotificationTemplate deactivate(
            UUID tenantId,
            UUID templateId
    ) {

        NotificationTemplate current =
                lockAndReload(
                        tenantId,
                        templateId
                );

        if (!current.active()) {

            return current;
        }

        NotificationTemplate updated =
                current.deactivate(
                        databaseTime.now()
                );

        persistStatus(updated);

        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationTemplate get(
            UUID tenantId,
            UUID templateId
    ) {

        return requireTemplate(
                tenantId,
                templateId
        );
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPage<NotificationTemplate> findVersions(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);

        int limit = NotificationPage.limit(
                page,
                size
        );

        long offset = NotificationPage.offset(
                page,
                size
        );

        var records = repository.findVersions(
                tenantId,
                eventType,
                channel,
                limit,
                offset
        );

        return NotificationPage.from(
                records,
                page,
                size
        );
    }

    private NotificationTemplate lockAndReload(
            UUID tenantId,
            UUID templateId
    ) {

        NotificationTemplate initial =
                requireTemplate(
                        tenantId,
                        templateId
                );

        lock.lock(
                tenantId,
                initial.eventType(),
                initial.channel()
        );

        return requireTemplate(
                tenantId,
                templateId
        );
    }

    private NotificationTemplate requireTemplate(
            UUID tenantId,
            UUID templateId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(templateId);

        return repository.findById(
                tenantId,
                templateId
        ).orElseThrow(
                () -> new NotificationDomainException(
                        "Notification template not found"
                )
        );
    }

    private void persistStatus(
            NotificationTemplate template
    ) {

        if (!repository.updateActiveStatus(template)) {

            throw new NotificationDomainException(
                    "Concurrent notification template modification"
            );
        }
    }
}
