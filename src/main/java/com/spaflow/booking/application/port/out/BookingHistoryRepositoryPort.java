package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.BookingStatusHistory;

import java.util.List;
import java.util.UUID;

public interface BookingHistoryRepositoryPort {

    void save(BookingStatusHistory history);

    List<BookingStatusHistory> findByBookingId(
            UUID tenantId,
            UUID bookingId
    );
}
