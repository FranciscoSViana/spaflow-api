package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationOutbox;
import com.spaflow.notification.domain.service.NotificationIdempotencyKeyFactory;
import com.spaflow.notification.domain.service.NotificationTemplateRenderer;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class NotificationEnqueueService
        implements NotificationEnqueueUseCase {

    private final NotificationPreferenceRepositoryPort preferences;

    private final NotificationTemplateRepositoryPort templates;

    private final NotificationOutboxRepositoryPort outbox;

    private final NotificationPayloadCryptoPort crypto;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    private final NotificationTemplateRenderer renderer =
            new NotificationTemplateRenderer();

    private final NotificationIdempotencyKeyFactory keyFactory =
            new NotificationIdempotencyKeyFactory();

    public NotificationEnqueueService(
            NotificationPreferenceRepositoryPort preferences,
            NotificationTemplateRepositoryPort templates,
            NotificationOutboxRepositoryPort outbox,
            NotificationPayloadCryptoPort crypto,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime
    ) {

        this.preferences = preferences;
        this.templates = templates;
        this.outbox = outbox;
        this.crypto = crypto;
        this.lock = lock;
        this.databaseTime = databaseTime;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public EnqueueResult enqueue(
            EnqueueCommand command
    ) {

        Objects.requireNonNull(command);

        String idempotencyKey = keyFactory.create(
                command.tenantId(),
                command.eventType(),
                command.channel(),
                command.reference()
        );

        lock.lock(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        var existing = outbox.findByIdempotencyKey(
                command.tenantId(),
                command.eventType(),
                command.channel(),
                idempotencyKey
        );

        if (existing.isPresent()) {

            return new EnqueueResult(
                    Outcome.ALREADY_ENQUEUED,
                    existing.get().id()
            );
        }

        var preference =
                preferences.findByEventAndChannel(
                        command.tenantId(),
                        command.eventType(),
                        command.channel()
                );

        if (preference.isEmpty()
                || !preference.get().enabled()) {

            return skipped(Outcome.DISABLED);
        }

        Instant now = databaseTime.now();

        Instant scheduledAt =
                command.scheduledAt() == null
                        ? now
                        : command.scheduledAt();

        if (scheduledAt.isBefore(now)) {

            scheduledAt = now;
        }

        if (!command.expiresAt().isAfter(scheduledAt)) {

            return skipped(Outcome.EXPIRED);
        }

        if (command.destination() == null
                || command.destination().isBlank()) {

            return skipped(
                    Outcome.DESTINATION_UNAVAILABLE
            );
        }

        var template = templates.findActive(
                command.tenantId(),
                command.eventType(),
                command.channel()
        );

        if (template.isEmpty()) {

            return skipped(
                    Outcome.TEMPLATE_NOT_CONFIGURED
            );
        }

        UUID notificationId = UUID.randomUUID();

        var message = renderer.render(
                template.get(),
                command.destination(),
                command.variables()
        );

        var encryptedPayload = crypto.encrypt(
                command.tenantId(),
                notificationId,
                message
        );

        NotificationOutbox notification =
                NotificationOutbox.create(
                        notificationId,
                        command.tenantId(),
                        command.eventType(),
                        command.channel(),
                        command.reference(),
                        template.get().id(),
                        idempotencyKey,
                        encryptedPayload,
                        NotificationOutbox.DEFAULT_MAX_ATTEMPTS,
                        scheduledAt,
                        command.expiresAt(),
                        now
                );

        if (outbox.insertIfAbsent(notification)) {

            return new EnqueueResult(
                    Outcome.ENQUEUED,
                    notificationId
            );
        }

        var concurrent =
                outbox.findByIdempotencyKey(
                        command.tenantId(),
                        command.eventType(),
                        command.channel(),
                        idempotencyKey
                ).orElseThrow(
                        () -> new NotificationDomainException(
                                "Notification idempotency conflict"
                        )
                );

        return new EnqueueResult(
                Outcome.ALREADY_ENQUEUED,
                concurrent.id()
        );
    }

    private EnqueueResult skipped(
            Outcome outcome
    ) {

        return new EnqueueResult(
                outcome,
                null
        );
    }
}
