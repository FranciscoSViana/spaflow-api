package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialBookingQueryPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Component
public class FinancialBookingQueryAdapter
        implements FinancialBookingQueryPort {

    private final BookingRepositoryPort bookings;

    public FinancialBookingQueryAdapter(
            BookingRepositoryPort bookings
    ) {
        this.bookings = bookings;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Snapshot> findByIdForUpdate(
            UUID tenantId,
            UUID appointmentId
    ) {

        return bookings.findByIdForUpdate(
                        tenantId,
                        appointmentId
                )
                .map(booking -> new Snapshot(
                        booking.id(),
                        booking.tenantId(),
                        booking.priceSnapshot(),
                        booking.status().name()
                ));
    }
}
