package com.spaflow.dashboard.domain.model;

import java.time.DayOfWeek;
import java.util.Objects;

public record BookingDemandItem(

        DayOfWeek dayOfWeek,

        int hour,

        BookingStatusSummary bookings

) {

    public BookingDemandItem {

        Objects.requireNonNull(dayOfWeek);
        Objects.requireNonNull(bookings);

        if (hour < 0 || hour > 23) {

            throw new IllegalArgumentException(
                    "Invalid demand hour"
            );
        }
    }

    public static BookingDemandItem empty(

            DayOfWeek dayOfWeek,

            int hour

    ) {

        return new BookingDemandItem(

                dayOfWeek,

                hour,

                BookingStatusSummary.empty()
        );
    }
}
