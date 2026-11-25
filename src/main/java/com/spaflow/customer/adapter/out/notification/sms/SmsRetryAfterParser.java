package com.spaflow.customer.adapter.out.notification.sms;

import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Optional;

public final class SmsRetryAfterParser {

    private static final Duration MAX_DELAY =
            Duration.ofDays(365);

    private SmsRetryAfterParser() {
    }

    public static Optional<Duration> parse(
            String value,
            Instant now
    ) {

        if (value == null || value.isBlank()) {

            return Optional.empty();
        }

        String normalized = value.strip();

        if (normalized.matches("[0-9]+")) {

            return Optional.of(
                    parseSeconds(normalized)
            );
        }

        return parseHttpDate(normalized, now);
    }

    private static Duration parseSeconds(
            String value
    ) {

        try {

            long seconds = Long.parseLong(value);

            return limit(
                    Duration.ofSeconds(seconds)
            );

        } catch (NumberFormatException exception) {

            return MAX_DELAY;
        }
    }

    private static Optional<Duration> parseHttpDate(
            String value,
            Instant now
    ) {

        try {

            Instant retryAt = ZonedDateTime.parse(

                    value,

                    DateTimeFormatter.RFC_1123_DATE_TIME

            ).toInstant();

            Duration delay =
                    Duration.between(now, retryAt);

            if (delay.isNegative()) {

                return Optional.of(Duration.ZERO);
            }

            return Optional.of(limit(delay));

        } catch (DateTimeParseException exception) {

            return Optional.empty();
        }
    }

    private static Duration limit(Duration delay) {

        return delay.compareTo(MAX_DELAY) > 0

                ? MAX_DELAY

                : delay;
    }
}
