package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.BookingRescheduleHistory;

import java.util.List;
import java.util.UUID;

public interface BookingRescheduleHistoryRepositoryPort {

    void save(BookingRescheduleHistory history);

    List<BookingRescheduleHistory> findByBookingId(
            UUID tenantId,
            UUID bookingId
    );

    long countByBookingId(
            UUID tenantId,
            UUID bookingId
    );
}
