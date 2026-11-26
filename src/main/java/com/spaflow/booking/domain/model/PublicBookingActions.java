package com.spaflow.booking.domain.model;

public record PublicBookingActions(
        boolean canCancel,
        boolean canReschedule
) {

    public static PublicBookingActions unavailable() {

        return new PublicBookingActions(
                false,
                false
        );
    }
}
