package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class ListBookingReschedulesUseCase {

    private final BookingRepositoryPort bookingRepository;
    private final BookingRescheduleHistoryRepositoryPort historyRepository;

    public ListBookingReschedulesUseCase(
            BookingRepositoryPort bookingRepository,
            BookingRescheduleHistoryRepositoryPort historyRepository
    ) {
        this.bookingRepository = bookingRepository;
        this.historyRepository = historyRepository;
    }

    @Transactional(readOnly = true)
    public List<BookingRescheduleHistory> execute(
            UUID tenantId,
            UUID bookingId
    ) {
        bookingRepository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);

        return historyRepository.findByBookingId(tenantId, bookingId);
    }
}
