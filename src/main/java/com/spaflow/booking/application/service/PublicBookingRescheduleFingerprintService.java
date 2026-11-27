package com.spaflow.booking.application.service;

import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

@Component
public class PublicBookingRescheduleFingerprintService {

    private static final String DOMAIN = "SPAFLOW_PUBLIC_BOOKING_RESCHEDULE_V2";

    public String generate(
            UUID tenantId,
            UUID bookingId,
            Instant expectedStart,
            long expectedScheduleRevision,
            Instant requestedStart,
            String normalizedReason
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(bookingId);
        Objects.requireNonNull(expectedStart);
        Objects.requireNonNull(requestedStart);

        if (expectedScheduleRevision < 0) {
            throw new IllegalArgumentException(
                    "A revisão esperada não pode ser negativa."
            );
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            update(digest, DOMAIN);

            update(digest, tenantId.toString());

            update(digest, bookingId.toString());

            update(digest, expectedStart.toString());

            update(
                    digest,
                    Long.toString(expectedScheduleRevision)
            );

            update(digest, requestedStart.toString());

            update(digest, normalizedReason);

            return HexFormat.of().formatHex(
                    digest.digest()
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo SHA-256 indisponível.",
                    exception
            );
        }
    }

    private void update(
            MessageDigest digest,
            String value
    ) {

        if (value == null) {

            digest.update(
                    ByteBuffer.allocate(Integer.BYTES)
                            .putInt(-1)
                            .array()
            );

            return;
        }

        byte[] bytes = value.getBytes(
                StandardCharsets.UTF_8
        );

        digest.update(
                ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array()
        );

        digest.update(bytes);
    }
}
