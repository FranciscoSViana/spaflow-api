package com.spaflow.access.domain.model;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

public record PlatformAuditQuery(
        Instant from,
        Instant to,
        PlatformAuditEvent.Source source,
        UUID tenantId,
        UUID actorUserId,
        String action,
        int page,
        int size
) {

    public static final int MAX_PAGE_SIZE = 100;

    public static final int MAX_PAGE = 10_000;

    public static final Duration MAX_PERIOD =
            Duration.ofDays(90);

    private static final Pattern ACTION_PATTERN =
            Pattern.compile("^[A-Z0-9_]{1,100}$");

    public PlatformAuditQuery {

        if (from == null || to == null) {

            throw new IllegalArgumentException(
                    "Audit period is required."
            );
        }

        if (!from.isBefore(to)) {

            throw new IllegalArgumentException(
                    "Invalid audit period."
            );
        }

        if (Duration.between(from, to)
                .compareTo(MAX_PERIOD) > 0) {

            throw new IllegalArgumentException(
                    "Audit period exceeds 90 days."
            );
        }

        if (page < 0 || page > MAX_PAGE) {

            throw new IllegalArgumentException(
                    "Invalid audit page."
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Invalid audit page size."
            );
        }

        if (action != null
                && !ACTION_PATTERN.matcher(action).matches()) {

            throw new IllegalArgumentException(
                    "Invalid audit action."
            );
        }
    }

    public long offset() {

        return Math.multiplyExact(
                (long) page,
                size
        );
    }
}
