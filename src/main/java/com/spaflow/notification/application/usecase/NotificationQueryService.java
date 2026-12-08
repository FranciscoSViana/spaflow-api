package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.port.in.NotificationQueryUseCase;
import com.spaflow.notification.application.port.out.NotificationAttemptRepositoryPort;
import com.spaflow.notification.application.port.out.NotificationOutboxRepositoryPort;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class NotificationQueryService
        implements NotificationQueryUseCase {

    private static final int MAX_PAGE_SIZE = 100;

    private static final long MAX_OFFSET = 100_000;

    private final NotificationOutboxRepositoryPort outbox;

    private final NotificationAttemptRepositoryPort attempts;

    public NotificationQueryService(
            NotificationOutboxRepositoryPort outbox,
            NotificationAttemptRepositoryPort attempts
    ) {

        this.outbox = outbox;
        this.attempts = attempts;
    }

    @Override
    public NotificationSummary get(
            UUID tenantId,
            UUID notificationId
    ) {

        return NotificationSummary.from(
                requireNotification(
                        tenantId,
                        notificationId
                )
        );
    }

    @Override
    public List<NotificationSummary> findAll(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationStatus status,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);

        long offset = offset(page, size);

        return outbox.findAll(
                        tenantId,
                        eventType,
                        channel,
                        status,
                        size,
                        offset
                )
                .stream()
                .map(NotificationSummary::from)
                .toList();
    }

    @Override
    public List<NotificationSummary> findByReference(
            UUID tenantId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(referenceType);
        Objects.requireNonNull(referenceId);

        long offset = offset(page, size);

        return outbox.findByReference(
                        tenantId,
                        referenceType,
                        referenceId,
                        size,
                        offset
                )
                .stream()
                .map(NotificationSummary::from)
                .toList();
    }

    @Override
    public List<NotificationAttempt> findAttempts(
            UUID tenantId,
            UUID notificationId,
            int page,
            int size
    ) {

        long offset = offset(page, size);

        requireNotification(
                tenantId,
                notificationId
        );

        return attempts.findByNotificationId(
                tenantId,
                notificationId,
                size,
                offset
        );
    }

    private NotificationOutbox requireNotification(
            UUID tenantId,
            UUID notificationId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);

        return outbox.findById(
                tenantId,
                notificationId
        ).orElseThrow(
                () -> new NotificationDomainException(
                        "Notification not found"
                )
        );
    }

    private long offset(
            int page,
            int size
    ) {

        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw new NotificationDomainException(
                    "Invalid notification pagination"
            );
        }

        long offset = (long) page * size;

        if (offset > MAX_OFFSET) {

            throw new NotificationDomainException(
                    "Notification pagination exceeds limit"
            );
        }

        return offset;
    }
}
