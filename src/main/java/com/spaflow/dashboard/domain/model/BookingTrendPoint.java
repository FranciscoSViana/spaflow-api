package com.spaflow.dashboard.domain.model;

import java.time.LocalDate;
import java.util.Objects;

public record BookingTrendPoint(

        LocalDate from,

        LocalDate to,

        BookingStatusSummary bookings

) {

    public BookingTrendPoint {

        Objects.requireNonNull(from);

        Objects.requireNonNull(to);

        Objects.requireNonNull(bookings);

        if (to.isBefore(from)) {

            throw new IllegalArgumentException(
                    "Intervalo do indicador inválido."
            );
        }
    }
}
