package com.spaflow.notification.adapter.in.web.dto;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import jakarta.validation.constraints.*;

public final class NotificationRequests {

    private NotificationRequests() {
    }

    public record SavePreferenceRequest(

            @NotNull
            NotificationEventType eventType,

            @NotNull
            NotificationChannel channel,

            @NotNull
            Boolean enabled,

            @Min(15)
            @Max(10080)
            Integer reminderOffsetMinutes,

            @PositiveOrZero
            Long expectedVersion

    ) {
    }

    public record CreateTemplateRequest(

            @NotNull
            NotificationEventType eventType,

            @NotNull
            NotificationChannel channel,

            @Size(max = 200)
            String subject,

            @NotBlank
            @Size(max = 10000)
            String body

    ) {

        @Override
        public String toString() {

            return "CreateTemplateRequest["
                    + "eventType=" + eventType
                    + ", channel=" + channel
                    + ", content=REDACTED]";
        }
    }
}
