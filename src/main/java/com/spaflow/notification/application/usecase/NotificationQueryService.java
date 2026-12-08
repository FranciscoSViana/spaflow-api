package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.model.NotificationPage;
import com.spaflow.notification.application.port.in.NotificationQueryUseCase;
import com.spaflow.notification.application.port.out.NotificationAttemptRepositoryPort;
import com.spaflow.notification.application.port.out.NotificationOutboxRepositoryPort;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class NotificationQueryService implements NotificationQueryUseCase {

    private final NotificationOutboxRepositoryPort outbox;

    private final NotificationAttemptRepositoryPort attempts;

    public NotificationQueryService(
            NotificationOutboxRepositoryPort outbox,
            NotificationAttemptRepositoryPort attempts
    ) {

        this.outbox =
                Objects.requireNonNull(outbox);

        this.attempts =
                Objects.requireNonNull(attempts);
    }

    @Override
    public NotificationSummary get(
            UUID tenantId,
            UUID notificationId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);

        return outbox.findById(
                tenantId,
                notificationId
        ).map(
                NotificationSummary::from
        ).orElseThrow(
                () -> new NotificationDomainException(
                        "Notification not found"
                )
        );
    }

    @Override
    public NotificationPage<NotificationSummary> findAll(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationStatus status,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);

        int limit = NotificationPage.limit(
                page,
                size
        );

        long offset = NotificationPage.offset(
                page,
                size
        );

        var records = outbox.findAll(
                tenantId,
                eventType,
                channel,
                status,
                limit,
                offset
        );

        return NotificationPage.from(
                records,
                page,
                size
        ).map(NotificationSummary::from);
    }

    @Override
    public NotificationPage<NotificationSummary> findByReference(
            UUID tenantId,
            NotificationReferenceType referenceType,
            UUID referenceId,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(referenceType);
        Objects.requireNonNull(referenceId);

        int limit = NotificationPage.limit(
                page,
                size
        );

        long offset = NotificationPage.offset(
                page,
                size
        );

        var records = outbox.findByReference(
                tenantId,
                referenceType,
                referenceId,
                limit,
                offset
        );

        return NotificationPage.from(
                records,
                page,
                size
        ).map(NotificationSummary::from);
    }

    @Override
    public NotificationPage<NotificationAttempt> findAttempts(
            UUID tenantId,
            UUID notificationId,
            int page,
            int size
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);

        int limit = NotificationPage.limit(
                page,
                size
        );

        long offset = NotificationPage.offset(
                page,
                size
        );

        get(
                tenantId,
                notificationId
        );

        var records = attempts.findByNotificationId(
                tenantId,
                notificationId,
                limit,
                offset
        );

        return NotificationPage.from(
                records,
                page,
                size
        );
    }
}
