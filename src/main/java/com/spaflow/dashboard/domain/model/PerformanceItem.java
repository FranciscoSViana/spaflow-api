package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.UUID;

public record PerformanceItem(

        UUID id,

        String name,

        BookingStatusSummary bookings,

        long completedMinutes

) {

    public PerformanceItem {

        Objects.requireNonNull(id);
        Objects.requireNonNull(name);
        Objects.requireNonNull(bookings);

        if (name.isBlank()) {

            throw new IllegalArgumentException(
                    "Performance item name is required"
            );
        }

        if (completedMinutes < 0) {

            throw new IllegalArgumentException(
                    "Completed minutes cannot be negative"
            );
        }

        if (bookings.completed() == 0
                && completedMinutes != 0) {

            throw new IllegalArgumentException(
                    "Invalid completed minutes"
            );
        }
    }

    public long totalBookings() {

        return bookings.total();
    }

    public BigDecimal completionRate() {

        return bookings.completionRate();
    }

    public BigDecimal cancellationRate() {

        return bookings.cancellationRate();
    }

    public BigDecimal noShowRate() {

        return bookings.noShowRate();
    }
}
