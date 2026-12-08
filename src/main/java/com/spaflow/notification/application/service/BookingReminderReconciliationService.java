package com.spaflow.notification.application.service;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.out.*;
import com.spaflow.notification.application.port.out.BookingReminderReconciliationPort.ReminderCandidate;
import com.spaflow.notification.application.port.out.NotificationReminderReactivationPort.ReactivationCommand;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.domain.service.NotificationIdempotencyKeyFactory;
import com.spaflow.notification.domain.service.NotificationTemplateRenderer;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

@Service
public class BookingReminderReconciliationService {

    private static final NotificationEventType EVENT =
            NotificationEventType.BOOKING_REMINDER;

    private final BookingNotificationContextPort contexts;

    private final NotificationPreferenceRepositoryPort preferences;

    private final NotificationTemplateRepositoryPort templates;

    private final NotificationOutboxRepositoryPort outbox;

    private final NotificationEnqueueUseCase enqueue;

    private final NotificationReminderReactivationPort reactivation;

    private final NotificationPayloadCryptoPort crypto;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    private final NotificationTemplateRenderer renderer =
            new NotificationTemplateRenderer();

    private final NotificationIdempotencyKeyFactory keyFactory =
            new NotificationIdempotencyKeyFactory();

    public BookingReminderReconciliationService(
            BookingNotificationContextPort contexts,
            NotificationPreferenceRepositoryPort preferences,
            NotificationTemplateRepositoryPort templates,
            NotificationOutboxRepositoryPort outbox,
            NotificationEnqueueUseCase enqueue,
            NotificationReminderReactivationPort reactivation,
            NotificationPayloadCryptoPort crypto,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime
    ) {

        this.contexts = Objects.requireNonNull(contexts);
        this.preferences = Objects.requireNonNull(preferences);
        this.templates = Objects.requireNonNull(templates);
        this.outbox = Objects.requireNonNull(outbox);
        this.enqueue = Objects.requireNonNull(enqueue);
        this.reactivation = Objects.requireNonNull(reactivation);
        this.crypto = Objects.requireNonNull(crypto);
        this.lock = Objects.requireNonNull(lock);
        this.databaseTime = Objects.requireNonNull(databaseTime);
    }

    public enum Outcome {

        ENQUEUED,

        REACTIVATED,

        ALREADY_EXISTS,

        INELIGIBLE,

        DISABLED,

        TEMPLATE_NOT_CONFIGURED,

        DESTINATION_UNAVAILABLE,

        CONCURRENT_MODIFICATION
    }

    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public Outcome reconcile(
            ReminderCandidate candidate
    ) {

        Objects.requireNonNull(candidate);

        lock.lock(
                candidate.tenantId(),
                EVENT,
                candidate.channel()
        );

        var preference = preferences.findByEventAndChannel(
                candidate.tenantId(),
                EVENT,
                candidate.channel()
        );

        if (preference.isEmpty()
                || !preference.get().enabled()) {

            return Outcome.DISABLED;
        }

        Integer offset =
                preference.get().reminderOffsetMinutes();

        if (offset == null) {

            return Outcome.INELIGIBLE;
        }

        var contextResult = contexts.findById(
                candidate.tenantId(),
                candidate.bookingId()
        );

        if (contextResult.isEmpty()) {

            return Outcome.INELIGIBLE;
        }

        var context = contextResult.get();

        if (!context.tenantId().equals(candidate.tenantId())
                || !context.bookingId().equals(candidate.bookingId())) {

            throw new IllegalStateException(
                    "Reminder reconciliation context mismatch"
            );
        }

        if (!context.isConfirmed()
                || context.scheduleRevision()
                != candidate.scheduleRevision()) {

            return Outcome.INELIGIBLE;
        }

        Instant now = databaseTime.now();

        Instant scheduledAt = context.start().minus(
                Duration.ofMinutes(offset)
        );

        if (!scheduledAt.isAfter(now)) {

            return Outcome.INELIGIBLE;
        }

        String destination =
                context.destination(candidate.channel());

        if (destination == null || destination.isBlank()) {

            return Outcome.DESTINATION_UNAVAILABLE;
        }

        var reference = NotificationReference.booking(
                context.bookingId(),
                context.scheduleRevision()
        );

        String idempotencyKey = keyFactory.create(
                candidate.tenantId(),
                EVENT,
                candidate.channel(),
                reference
        );

        var existing = outbox.findByIdempotencyKey(
                candidate.tenantId(),
                EVENT,
                candidate.channel(),
                idempotencyKey
        );

        if (existing.isEmpty()) {

            if (candidate.requiresReactivation()) {

                return Outcome.CONCURRENT_MODIFICATION;
            }

            return enqueueNew(
                    candidate,
                    context,
                    reference,
                    destination,
                    scheduledAt
            );
        }

        var notification = existing.get();

        if (!notification.tenantId().equals(candidate.tenantId())
                || notification.eventType() != EVENT
                || notification.channel() != candidate.channel()
                || !notification.reference().equals(reference)) {

            throw new IllegalStateException(
                    "Reminder reconciliation outbox mismatch"
            );
        }

        if (!candidate.requiresReactivation()) {

            return Outcome.ALREADY_EXISTS;
        }

        if (!notification.id().equals(
                candidate.cancelledNotificationId()
        )) {

            return Outcome.CONCURRENT_MODIFICATION;
        }

        if (notification.status() != NotificationStatus.CANCELLED
                || notification.attempts() != 0
                || notification.sentAt() != null
                || notification.claimToken() != null
                || notification.lockedUntil() != null
                || notification.finishedAt() == null) {

            return Outcome.ALREADY_EXISTS;
        }

        String reason = notification.lastErrorCode();

        if (!"REMINDER_PREFERENCE_DISABLED".equals(reason)
                && !"REMINDER_SCHEDULE_INVALID".equals(reason)) {

            return Outcome.INELIGIBLE;
        }

        var template = templates.findActive(
                candidate.tenantId(),
                EVENT,
                candidate.channel()
        );

        if (template.isEmpty()) {

            return Outcome.TEMPLATE_NOT_CONFIGURED;
        }

        var message = renderer.render(
                template.get(),
                destination,
                BookingNotificationVariables.from(context)
        );

        var encryptedPayload = crypto.encrypt(
                candidate.tenantId(),
                notification.id(),
                message
        );

        if (!scheduledAt.isAfter(databaseTime.now())) {

            return Outcome.INELIGIBLE;
        }

        boolean updated = reactivation.reactivate(
                new ReactivationCommand(
                        candidate.tenantId(),
                        notification.id(),
                        context.bookingId(),
                        context.scheduleRevision(),
                        candidate.channel(),
                        template.get().id(),
                        encryptedPayload,
                        scheduledAt,
                        context.start()
                )
        );

        return updated
                ? Outcome.REACTIVATED
                : Outcome.CONCURRENT_MODIFICATION;
    }

    private Outcome enqueueNew(
            ReminderCandidate candidate,
            BookingNotificationContextPort.BookingContext context,
            NotificationReference reference,
            String destination,
            Instant scheduledAt
    ) {

        if (!scheduledAt.isAfter(databaseTime.now())) {

            return Outcome.INELIGIBLE;
        }

        var result = enqueue.enqueue(
                new EnqueueCommand(
                        candidate.tenantId(),
                        EVENT,
                        candidate.channel(),
                        reference,
                        destination,
                        BookingNotificationVariables.from(context),
                        scheduledAt,
                        context.start()
                )
        );

        return switch (result.outcome()) {

            case ENQUEUED -> Outcome.ENQUEUED;

            case ALREADY_ENQUEUED -> Outcome.ALREADY_EXISTS;

            case DISABLED -> Outcome.DISABLED;

            case TEMPLATE_NOT_CONFIGURED -> Outcome.TEMPLATE_NOT_CONFIGURED;

            case DESTINATION_UNAVAILABLE -> Outcome.DESTINATION_UNAVAILABLE;

            case EXPIRED -> Outcome.INELIGIBLE;
        };
    }
}
