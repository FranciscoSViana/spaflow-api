package com.spaflow.notification.domain.service;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

public final class NotificationIdempotencyKeyFactory {

    private static final String PREFIX =
            "SPAFLOW_NOTIFICATION_V1";

    public String create(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            NotificationReference reference
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);
        Objects.requireNonNull(reference);

        reference.validateFor(eventType);

        String canonical = String.join(
                "|",
                PREFIX,
                tenantId.toString(),
                eventType.name(),
                channel.name(),
                reference.type().name(),
                reference.id().toString(),
                reference.revision() == null
                        ? "-"
                        : reference.revision().toString()
        );

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    canonical.getBytes(
                            StandardCharsets.UTF_8
                    )
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 algorithm unavailable",
                    exception
            );
        }
    }
}
