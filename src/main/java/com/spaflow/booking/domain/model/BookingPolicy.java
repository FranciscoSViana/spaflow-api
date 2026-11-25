package com.spaflow.booking.domain.model;

public record BookingPolicy(
        int minimumBookingNoticeMinutes,
        int maximumBookingAdvanceDays,
        int minimumCancellationNoticeHours,
        int minimumRescheduleNoticeHours,
        int maximumFutureBookingsPerCustomer,
        int maximumReschedulesPerBooking
) {
    public BookingPolicy {
        if (minimumBookingNoticeMinutes < 0
                || maximumBookingAdvanceDays < 1
                || minimumCancellationNoticeHours < 0
                || minimumRescheduleNoticeHours < 0
                || maximumFutureBookingsPerCustomer < 1
                || maximumReschedulesPerBooking < 0) {
            throw new IllegalArgumentException(
                    "Invalid booking policy configuration"
            );
        }
    }

    public static BookingPolicy defaults() {
        return new BookingPolicy(
                120,
                60,
                12,
                24,
                3,
                2
        );
    }
}
