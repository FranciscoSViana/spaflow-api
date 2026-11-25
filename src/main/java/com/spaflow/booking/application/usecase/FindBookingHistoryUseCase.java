package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class FindBookingHistoryUseCase {

    private final BookingRepositoryPort bookingRepository;
    private final BookingHistoryRepositoryPort historyRepository;

    public FindBookingHistoryUseCase(
            BookingRepositoryPort bookingRepository,
            BookingHistoryRepositoryPort historyRepository
    ) {
        this.bookingRepository = bookingRepository;
        this.historyRepository = historyRepository;
    }

    @Transactional(readOnly = true)
    public List<BookingStatusHistory> execute(
            UUID tenantId,
            UUID bookingId
    ) {
        Objects.requireNonNull(tenantId, "Tenant obrigatório.");
        Objects.requireNonNull(bookingId, "Agendamento obrigatório.");

        bookingRepository.findById(tenantId, bookingId)
                .orElseThrow(BookingNotFoundException::new);

        return historyRepository.findByBookingId(
                tenantId,
                bookingId
        );
    }
}
