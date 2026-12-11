package com.spaflow.customer.application.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class CustomerPortalView {

    private CustomerPortalView() {
    }

    public record Profile(
            UUID userId,
            String fullName,
            String email,
            Instant emailVerifiedAt,
            Instant createdAt
    ) {
    }

    public record Spa(
            UUID tenantId,
            String name,
            String slug,
            String status,
            Instant linkedAt
    ) {
    }

    public record Booking(
            UUID id,
            UUID tenantId,
            String spaName,
            String spaSlug,
            String serviceName,
            Instant startAt,
            Instant endAt,
            String status,
            int durationMinutes,
            BigDecimal price
    ) {
    }

    public record Payment(
            UUID id,
            UUID tenantId,
            UUID bookingId,
            String spaName,
            String spaSlug,
            String serviceName,
            BigDecimal amount,
            BigDecimal refundedAmount,
            BigDecimal netAmount,
            String currency,
            String method,
            String source,
            String status,
            long refundCount,
            Instant receivedAt,
            Instant lastRefundedAt
    ) {
    }

    public record Page<T>(
            List<T> items,
            int page,
            int size,
            boolean hasNext
    ) {

        public Page {
            items = List.copyOf(items);
        }

        public static <T> Page<T> from(
                List<T> rows,
                int page,
                int size
        ) {

            boolean hasNext = rows.size() > size;

            List<T> items = hasNext
                    ? rows.subList(0, size)
                    : rows;

            return new Page<>(
                    items,
                    page,
                    size,
                    hasNext
            );
        }
    }
}
