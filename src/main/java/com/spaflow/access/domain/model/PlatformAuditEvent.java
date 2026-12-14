package com.spaflow.access.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PlatformAuditEvent(
        UUID id,
        Source source,
        UUID actorUserId,
        UUID targetUserId,
        UUID tenantId,
        String action,
        String outcome,
        Instant createdAt
) {

    public enum Source {
        ACCESS,
        SECURITY
    }

    public PlatformAuditEvent {

        Objects.requireNonNull(id);
        Objects.requireNonNull(source);
        Objects.requireNonNull(createdAt);

        if (action == null || action.isBlank()) {

            throw new IllegalArgumentException(
                    "Audit action is required."
            );
        }

        if (source == Source.ACCESS && outcome != null) {

            throw new IllegalArgumentException(
                    "Access audit outcome must be null."
            );
        }

        if (source == Source.SECURITY
                && !"SUCCESS".equals(outcome)
                && !"FAILURE".equals(outcome)) {

            throw new IllegalArgumentException(
                    "Invalid security audit outcome."
            );
        }
    }
}
