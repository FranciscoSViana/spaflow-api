package com.spaflow.notification.domain.model;

import java.util.Objects;

public record NotificationMessage(

        NotificationChannel channel,

        String destination,

        String subject,

        String body

) {

    public NotificationMessage {

        Objects.requireNonNull(
                channel,
                "Notification channel is required"
        );

        NotificationValidation.requiredText(
                destination,
                254,
                "notification destination"
        );

        NotificationValidation.require(
                !destination.contains("\r")
                        && !destination.contains("\n"),
                "Invalid notification destination"
        );

        if (channel.requiresSubject()) {

            NotificationValidation.requiredText(
                    subject,
                    200,
                    "notification subject"
            );

            NotificationValidation.require(
                    !subject.contains("\r")
                            && !subject.contains("\n"),
                    "Invalid notification subject"
            );

        } else {

            NotificationValidation.require(
                    subject == null,
                    "Subject is not allowed for this channel"
            );
        }

        NotificationValidation.requiredText(
                body,
                10000,
                "notification body"
        );
    }

    @Override
    public String toString() {

        return "NotificationMessage["
                + "channel=" + channel
                + ", content=REDACTED"
                + "]";
    }
}
