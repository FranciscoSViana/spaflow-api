package com.spaflow.notification.domain.service;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.notification.domain.model.NotificationTemplate;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class NotificationTemplateRenderer {

    private static final Pattern PLACEHOLDER =
            Pattern.compile(
                    "\\{\\{([a-zA-Z][a-zA-Z0-9]{0,63})\\}\\}"
            );

    private static final Set<String> BOOKING_VARIABLES =
            Set.of(
                    "tenantName",
                    "customerName",
                    "serviceName",
                    "professionalName",
                    "bookingDate",
                    "bookingTime",
                    "bookingEndTime",
                    "bookingReference"
            );

    private static final Set<String> PAYMENT_VARIABLES =
            Set.of(
                    "tenantName",
                    "customerName",
                    "serviceName",
                    "paymentAmount",
                    "paymentMethod",
                    "paymentDate",
                    "paymentReference"
            );

    private static final Set<String> REFUND_VARIABLES =
            Set.of(
                    "tenantName",
                    "customerName",
                    "serviceName",
                    "refundAmount",
                    "refundDate",
                    "refundReference"
            );

    public void validate(
            NotificationEventType eventType,
            String subject,
            String body
    ) {

        Objects.requireNonNull(eventType);

        validateText(eventType, subject);
        validateText(eventType, body);
    }

    public NotificationMessage render(
            NotificationTemplate template,
            String destination,
            Map<String, String> variables
    ) {

        Objects.requireNonNull(template);
        Objects.requireNonNull(variables);

        validate(
                template.eventType(),
                template.subject(),
                template.body()
        );

        return new NotificationMessage(
                template.channel(),
                destination,
                renderText(
                        template.subject(),
                        variables,
                        NotificationTemplate.MAX_SUBJECT_LENGTH
                ),
                renderText(
                        template.body(),
                        variables,
                        NotificationTemplate.MAX_BODY_LENGTH
                )
        );
    }

    private void validateText(
            NotificationEventType eventType,
            String text
    ) {

        if (text == null) {

            return;
        }

        Set<String> allowed = allowedVariables(eventType);

        Matcher matcher = PLACEHOLDER.matcher(text);

        while (matcher.find()) {

            if (!allowed.contains(matcher.group(1))) {

                throw new NotificationDomainException(
                        "Unsupported notification template variable"
                );
            }
        }

        String remaining = matcher.replaceAll("");

        if (remaining.contains("{{")
                || remaining.contains("}}")) {

            throw new NotificationDomainException(
                    "Malformed notification template placeholder"
            );
        }
    }

    private String renderText(
            String text,
            Map<String, String> variables,
            int maxLength
    ) {

        if (text == null) {

            return null;
        }

        Matcher matcher = PLACEHOLDER.matcher(text);

        StringBuilder result = new StringBuilder();

        while (matcher.find()) {

            String value = variables.get(matcher.group(1));

            if (value == null
                    || value.isBlank()
                    || value.length() > maxLength) {

                throw new NotificationDomainException(
                        "Missing or invalid notification template variable"
                );
            }

            matcher.appendReplacement(
                    result,
                    Matcher.quoteReplacement(value)
            );

            if (result.length() > maxLength) {

                throw new NotificationDomainException(
                        "Rendered notification exceeds maximum length"
                );
            }
        }

        matcher.appendTail(result);

        if (result.length() > maxLength) {

            throw new NotificationDomainException(
                    "Rendered notification exceeds maximum length"
            );
        }

        return result.toString();
    }

    private Set<String> allowedVariables(
            NotificationEventType eventType
    ) {

        return switch (eventType) {

            case BOOKING_REQUESTED,
                 BOOKING_CONFIRMED,
                 BOOKING_CANCELLED,
                 BOOKING_RESCHEDULED,
                 BOOKING_REMINDER -> BOOKING_VARIABLES;

            case PAYMENT_RECEIVED -> PAYMENT_VARIABLES;

            case PAYMENT_REFUNDED -> REFUND_VARIABLES;
        };
    }
}
