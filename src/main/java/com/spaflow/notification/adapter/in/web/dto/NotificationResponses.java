package com.spaflow.notification.adapter.in.web.dto;

import com.spaflow.notification.domain.model.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class NotificationResponses {

    private NotificationResponses() {
    }

    public record PreferenceResponse(

            UUID id,

            NotificationEventType eventType,

            NotificationChannel channel,

            boolean enabled,

            Integer reminderOffsetMinutes,

            long version,

            Instant createdAt,

            Instant updatedAt

    ) {

        public static PreferenceResponse from(
                NotificationPreference preference
        ) {

            return new PreferenceResponse(
                    preference.id(),
                    preference.eventType(),
                    preference.channel(),
                    preference.enabled(),
                    preference.reminderOffsetMinutes(),
                    preference.version(),
                    preference.createdAt(),
                    preference.updatedAt()
            );
        }
    }

    public record TemplateResponse(

            UUID id,

            NotificationEventType eventType,

            NotificationChannel channel,

            int templateVersion,

            String subject,

            String body,

            boolean active,

            Instant createdAt,

            Instant updatedAt

    ) {

        public static TemplateResponse from(
                NotificationTemplate template
        ) {

            return new TemplateResponse(
                    template.id(),
                    template.eventType(),
                    template.channel(),
                    template.templateVersion(),
                    template.subject(),
                    template.body(),
                    template.active(),
                    template.createdAt(),
                    template.updatedAt()
            );
        }

        @Override
        public String toString() {

            return "TemplateResponse["
                    + "id=" + id
                    + ", eventType=" + eventType
                    + ", channel=" + channel
                    + ", templateVersion=" + templateVersion
                    + ", active=" + active
                    + ", content=REDACTED]";
        }
    }

    public record NotificationResponse(

            UUID id,

            NotificationEventType eventType,

            NotificationChannel channel,

            NotificationReferenceType referenceType,

            UUID referenceId,

            Long referenceRevision,

            UUID templateId,

            NotificationStatus status,

            int attempts,

            int maxAttempts,

            Instant scheduledAt,

            Instant nextAttemptAt,

            Instant expiresAt,

            Instant sentAt,

            Instant finishedAt,

            String lastErrorCode,

            Instant createdAt,

            Instant updatedAt,

            String referenceRecordNumber

    ) {

        public static NotificationResponse from(NotificationSummary summary) {
            return from(summary, null);
        }

        public static NotificationResponse from(
                NotificationSummary summary,
                String referenceRecordNumber
        ) {

            return new NotificationResponse(
                    summary.id(),
                    summary.eventType(),
                    summary.channel(),
                    summary.reference().type(),
                    summary.reference().id(),
                    summary.reference().revision(),
                    summary.templateId(),
                    summary.status(),
                    summary.attempts(),
                    summary.maxAttempts(),
                    summary.scheduledAt(),
                    summary.nextAttemptAt(),
                    summary.expiresAt(),
                    summary.sentAt(),
                    summary.finishedAt(),
                    summary.lastErrorCode(),
                    summary.createdAt(),
                    summary.updatedAt(),
                    referenceRecordNumber
            );
        }
    }

    public record AttemptResponse(

            UUID id,

            UUID notificationId,

            int attemptNumber,

            NotificationAttemptOutcome outcome,

            String errorCode,

            Instant startedAt,

            Instant finishedAt

    ) {

        public static AttemptResponse from(
                NotificationAttempt attempt
        ) {

            return new AttemptResponse(
                    attempt.id(),
                    attempt.notificationId(),
                    attempt.attemptNumber(),
                    attempt.outcome(),
                    attempt.errorCode(),
                    attempt.startedAt(),
                    attempt.finishedAt()
            );
        }
    }

    public record PageResponse<T>(

            List<T> content,

            int page,

            int size,

            boolean hasNext

    ) {

        public PageResponse {

            content = List.copyOf(content);
        }
    }
}
