package com.spaflow.booking.adapter.in.web.dto;

import com.spaflow.booking.domain.model.BookingPolicy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record BookingPolicyRequest(
        @NotNull @Min(0) @Max(10080) Integer minimumBookingNoticeMinutes,
        @NotNull @Min(1) @Max(365) Integer maximumBookingAdvanceDays,
        @NotNull @Min(0) @Max(8760) Integer minimumCancellationNoticeHours,
        @NotNull @Min(0) @Max(8760) Integer minimumRescheduleNoticeHours,
        @NotNull @Min(1) @Max(1000) Integer maximumFutureBookingsPerCustomer,
        @NotNull @Min(0) @Max(1000) Integer maximumReschedulesPerBooking
) {
    public BookingPolicy toDomain() {
        return new BookingPolicy(
                minimumBookingNoticeMinutes, maximumBookingAdvanceDays,
                minimumCancellationNoticeHours, minimumRescheduleNoticeHours,
                maximumFutureBookingsPerCustomer, maximumReschedulesPerBooking
        );
    }
}
