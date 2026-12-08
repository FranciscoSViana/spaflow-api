package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.port.in.BookingNotificationUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.out.BookingNotificationContextPort;
import com.spaflow.notification.application.port.out.BookingNotificationContextPort.BookingContext;
import com.spaflow.notification.application.port.out.NotificationPreferenceRepositoryPort;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class BookingNotificationApplicationService
        implements BookingNotificationUseCase {

    private static final Duration CANCELLATION_VALIDITY =
            Duration.ofHours(24);

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd/MM/yyyy",
                    Locale.forLanguageTag("pt-BR")
            );

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern(
                    "HH:mm",
                    Locale.forLanguageTag("pt-BR")
            );

    private final BookingNotificationContextPort contexts;

    private final NotificationEnqueueUseCase enqueue;

    private final NotificationPreferenceRepositoryPort preferences;

    private final NotificationTemplateLockPort lock;

    private final DatabaseTimePort databaseTime;

    public BookingNotificationApplicationService(
            BookingNotificationContextPort contexts,
            NotificationEnqueueUseCase enqueue,
            NotificationPreferenceRepositoryPort preferences,
            NotificationTemplateLockPort lock,
            DatabaseTimePort databaseTime
    ) {

        this.contexts = Objects.requireNonNull(contexts);
        this.enqueue = Objects.requireNonNull(enqueue);
        this.preferences = Objects.requireNonNull(preferences);
        this.lock = Objects.requireNonNull(lock);
        this.databaseTime = Objects.requireNonNull(databaseTime);
    }

    @Override
    public void bookingRequested(
            UUID tenantId,
            UUID bookingId
    ) {

        BookingContext context = load(
                tenantId,
                bookingId
        );

        if (!context.isPendingConfirmation()) {

            return;
        }

        Instant now = databaseTime.now();

        Instant expiresAt = context.expiresAt() == null
                ? context.start()
                : earliest(
                context.expiresAt(),
                context.start()
        );

        enqueueEvent(
                context,
                NotificationEventType.BOOKING_REQUESTED,
                now,
                expiresAt
        );
    }

    @Override
    public void bookingConfirmed(
            UUID tenantId,
            UUID bookingId
    ) {

        BookingContext context = load(
                tenantId,
                bookingId
        );

        if (!context.isConfirmed()) {

            return;
        }

        Instant now = databaseTime.now();

        enqueueEvent(
                context,
                NotificationEventType.BOOKING_CONFIRMED,
                now,
                context.start()
        );

        scheduleReminder(
                context,
                now
        );
    }

    @Override
    public void bookingCancelled(
            UUID tenantId,
            UUID bookingId
    ) {

        BookingContext context = load(
                tenantId,
                bookingId
        );

        if (!context.isCancelled()) {

            return;
        }

        Instant now = databaseTime.now();

        enqueueEvent(
                context,
                NotificationEventType.BOOKING_CANCELLED,
                now,
                now.plus(CANCELLATION_VALIDITY)
        );
    }

    @Override
    public void bookingRescheduled(
            UUID tenantId,
            UUID bookingId
    ) {

        BookingContext context = load(
                tenantId,
                bookingId
        );

        if (!context.isConfirmed()
                && !context.isPendingConfirmation()) {

            return;
        }

        Instant now = databaseTime.now();

        Instant expiresAt = context.start();

        if (context.isPendingConfirmation()
                && context.expiresAt() != null) {

            expiresAt = earliest(
                    expiresAt,
                    context.expiresAt()
            );
        }

        enqueueEvent(
                context,
                NotificationEventType.BOOKING_RESCHEDULED,
                now,
                expiresAt
        );

        if (context.isConfirmed()) {

            scheduleReminder(
                    context,
                    now
            );
        }
    }

    private void enqueueEvent(
            BookingContext context,
            NotificationEventType eventType,
            Instant scheduledAt,
            Instant expiresAt
    ) {

        if (!expiresAt.isAfter(scheduledAt)) {

            return;
        }

        Map<String, String> variables =
                templateVariables(context);

        for (NotificationChannel channel
                : NotificationChannel.values()) {

            enqueue.enqueue(
                    new EnqueueCommand(
                            context.tenantId(),
                            eventType,
                            channel,
                            reference(context),
                            context.destination(channel),
                            variables,
                            scheduledAt,
                            expiresAt
                    )
            );
        }
    }

    private void scheduleReminder(
            BookingContext context,
            Instant now
    ) {

        if (!context.isConfirmed()
                || !context.start().isAfter(now)) {

            return;
        }

        NotificationEventType eventType =
                NotificationEventType.BOOKING_REMINDER;

        Map<String, String> variables =
                templateVariables(context);

        for (NotificationChannel channel
                : NotificationChannel.values()) {

            lock.lock(
                    context.tenantId(),
                    eventType,
                    channel
            );

            var preference =
                    preferences.findByEventAndChannel(
                            context.tenantId(),
                            eventType,
                            channel
                    );

            if (preference.isEmpty()
                    || !preference.get().enabled()) {

                continue;
            }

            Integer offset =
                    preference.get().reminderOffsetMinutes();

            if (offset == null) {

                throw new NotificationDomainException(
                        "Missing notification reminder offset"
                );
            }

            Instant scheduledAt =
                    context.start().minus(
                            Duration.ofMinutes(offset)
                    );

            if (!scheduledAt.isAfter(now)) {

                continue;
            }

            enqueue.enqueue(
                    new EnqueueCommand(
                            context.tenantId(),
                            eventType,
                            channel,
                            reference(context),
                            context.destination(channel),
                            variables,
                            scheduledAt,
                            context.start()
                    )
            );
        }
    }

    private BookingContext load(
            UUID tenantId,
            UUID bookingId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);

        return contexts.findById(
                tenantId,
                bookingId
        ).orElseThrow(
                () -> new NotificationDomainException(
                        "Booking notification context not found"
                )
        );
    }

    private NotificationReference reference(
            BookingContext context
    ) {

        return NotificationReference.booking(
                context.bookingId(),
                context.scheduleRevision()
        );
    }

    private Map<String, String> templateVariables(
            BookingContext context
    ) {

        var start = context.start()
                .atZone(context.zoneId());

        var end = context.end()
                .atZone(context.zoneId());

        return Map.of(
                "tenantName",
                context.tenantName(),

                "customerName",
                context.customerName(),

                "serviceName",
                context.serviceName(),

                "professionalName",
                context.professionalName(),

                "bookingDate",
                DATE_FORMAT.format(start),

                "bookingTime",
                TIME_FORMAT.format(start),

                "bookingEndTime",
                TIME_FORMAT.format(end),

                "bookingReference",
                context.bookingId().toString()
        );
    }

    private Instant earliest(
            Instant first,
            Instant second
    ) {

        return first.isBefore(second)
                ? first
                : second;
    }
}
