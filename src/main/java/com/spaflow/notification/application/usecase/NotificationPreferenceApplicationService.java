package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.out.NotificationPreferenceRepositoryPort;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.application.service.BookingReminderMaintenanceService;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class NotificationPreferenceApplicationService implements NotificationPreferenceUseCase {

    private final NotificationPreferenceRepositoryPort repository;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    private final BookingReminderMaintenanceService reminderMaintenance;

    public NotificationPreferenceApplicationService(
            NotificationPreferenceRepositoryPort repository,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime,
            BookingReminderMaintenanceService reminderMaintenance
    ) {

        this.repository =
                Objects.requireNonNull(repository);

        this.lock =
                Objects.requireNonNull(lock);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);

        this.reminderMaintenance =
                Objects.requireNonNull(reminderMaintenance);
    }

    @Override
    public NotificationPreference save(
            SavePreferenceCommand command
    ) {

        Objects.requireNonNull(command);
        Objects.requireNonNull(command.tenantId());
        Objects.requireNonNull(command.eventType());
        Objects.requireNonNull(command.channel());

        lock.lock(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        var existing = repository.findByEventAndChannel(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        Instant now = databaseTime.now();

        if (existing.isEmpty()) {

            if (command.expectedVersion() != null) {

                throw new NotificationDomainException(
                        "Notification preference does not exist"
                );
            }

            NotificationPreference created =
                    NotificationPreference.create(
                            command.tenantId(),
                            command.eventType(),
                            command.channel(),
                            command.enabled(),
                            command.reminderOffsetMinutes(),
                            now
                    );

            repository.insert(created);

            if (created.eventType().isReminder()) {

                reminderMaintenance.preferenceChanged(
                        null,
                        created
                );
            }

            return created;
        }

        NotificationPreference current = existing.get();

        if (command.expectedVersion() == null
                || command.expectedVersion() != current.version()) {

            throw new NotificationDomainException(
                    "Notification preference version conflict"
            );
        }

        Integer offset =
                command.reminderOffsetMinutes();

        if (command.eventType().isReminder()
                && offset == null) {

            offset = current.reminderOffsetMinutes();
        }

        NotificationPreference updated =
                current.update(
                        command.enabled(),
                        offset,
                        now
                );

        if (updated.equals(current)) {

            return current;
        }

        if (!repository.update(
                updated,
                current.version()
        )) {

            throw new NotificationDomainException(
                    "Concurrent notification preference modification"
            );
        }

        if (updated.eventType().isReminder()) {

            reminderMaintenance.preferenceChanged(
                    current,
                    updated
            );
        }

        return updated;
    }

    @Override
    @Transactional(readOnly = true)
    public NotificationPreference get(
            UUID tenantId,
            UUID preferenceId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(preferenceId);

        return repository.findById(
                tenantId,
                preferenceId
        ).orElseThrow(
                () -> new NotificationDomainException(
                        "Notification preference not found"
                )
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationPreference> findAll(
            UUID tenantId
    ) {

        Objects.requireNonNull(tenantId);

        return repository.findAll(tenantId);
    }
}
