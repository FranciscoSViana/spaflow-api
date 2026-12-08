package com.spaflow.notification.support;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.port.out.NotificationOutboxRepositoryPort;
import com.spaflow.notification.domain.model.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

public abstract class NotificationIntegrationTestSupport
        extends PublicBookingIntegrationTestSupport {

    protected static final NotificationChannel EMAIL =
            NotificationChannel.EMAIL;

    protected static final NotificationEventType CONFIRMED =
            NotificationEventType.BOOKING_CONFIRMED;

    protected static final NotificationEventType REMINDER =
            NotificationEventType.BOOKING_REMINDER;

    protected static final String DESTINATION =
            "notification-test@example.com";

    private static final String KEY_VERSION = "v1";

    private static final String NOTIFICATION_KEY =
            generateNotificationKey();

    @Autowired
    protected NotificationPreferenceUseCase preferences;

    @Autowired
    protected NotificationTemplateUseCase templates;

    @Autowired
    protected NotificationEnqueueUseCase enqueue;

    @Autowired
    protected NotificationOutboxRepositoryPort outbox;

    @DynamicPropertySource
    static void notificationProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spaflow.notification.worker.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.reconciliation.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.delivery.email.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.delivery.sms.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.crypto.active-key-version",
                () -> KEY_VERSION
        );

        registry.add(
                "spaflow.notification.crypto.keys." + KEY_VERSION,
                () -> NOTIFICATION_KEY
        );
    }

    private static String generateNotificationKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }

    protected NotificationPreference configurePreference(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            boolean enabled
    ) {

        Integer offset = eventType == REMINDER
                ? 1440
                : null;

        return preferences.save(
                new NotificationPreferenceUseCase
                        .SavePreferenceCommand(
                        tenantId,
                        eventType,
                        channel,
                        enabled,
                        offset,
                        null
                )
        );
    }

    protected NotificationTemplate configureTemplate(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        NotificationTemplate created =
                templates.createVersion(
                        new NotificationTemplateUseCase
                                .CreateTemplateCommand(
                                tenantId,
                                eventType,
                                channel,
                                "SpaFlow",
                                "Olá, {{customerName}}!"
                        )
                );

        return templates.activate(
                tenantId,
                created.id()
        );
    }

    protected void configureNotifications(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        configurePreference(
                tenantId,
                eventType,
                channel,
                true
        );

        configureTemplate(
                tenantId,
                eventType,
                channel
        );
    }

    protected NotificationEnqueueUseCase.EnqueueCommand
    createNotificationCommand(
            UUID tenantId,
            UUID bookingId,
            long revision,
            NotificationEventType eventType,
            Instant scheduledAt,
            Instant expiresAt
    ) {

        return new NotificationEnqueueUseCase.EnqueueCommand(
                tenantId,
                eventType,
                EMAIL,
                NotificationReference.booking(
                        bookingId,
                        revision
                ),
                DESTINATION,
                Map.of(
                        "customerName",
                        "Cliente de integração"
                ),
                scheduledAt,
                expiresAt
        );
    }

    protected NotificationEnqueueUseCase.EnqueueResult
    enqueueNotification(
            NotificationEnqueueUseCase.EnqueueCommand command
    ) {

        return transactions.execute(
                status -> enqueue.enqueue(command)
        );
    }

    protected long countNotifications(
            UUID tenantId,
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_outbox
                        WHERE tenant_id = ?
                          AND reference_type = 'BOOKING'
                          AND reference_id = ?
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        return count == null ? 0L : count;
    }

    protected Instant databaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) ->
                        rs.getTimestamp(1).toInstant()
        );
    }
}
