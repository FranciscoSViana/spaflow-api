package com.spaflow.dashboard.domain.model;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

public record OperationalDashboard(

        OperationalDashboardFilter filter,

        ZoneId timezone,

        Instant generatedAt,

        BookingStatusSummary bookings,

        long upcomingBookings

) {

    public OperationalDashboard {

        Objects.requireNonNull(filter);

        Objects.requireNonNull(timezone);

        Objects.requireNonNull(generatedAt);

        Objects.requireNonNull(bookings);

        if (upcomingBookings < 0) {

            throw new IllegalArgumentException(
                    "Quantidade de próximos agendamentos inválida."
            );
        }

        if (upcomingBookings > bookings.confirmed()) {

            throw new IllegalArgumentException(
                    "Próximos agendamentos excedem os confirmados."
            );
        }
    }
}
