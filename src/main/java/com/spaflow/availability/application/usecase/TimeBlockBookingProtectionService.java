package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.TimeBlock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
public class TimeBlockBookingProtectionService {

    private final ProtectedBookingQueryPort bookings;

    private final Clock clock;

    public TimeBlockBookingProtectionService(
            ProtectedBookingQueryPort bookings,
            Clock clock
    ) {

        this.bookings = bookings;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void validateCreation(
            TimeBlock block
    ) {

        Objects.requireNonNull(
                block,
                "Bloqueio obrigatório."
        );

        List<ProtectedBooking> conflictingBookings =
                bookings.findConflictingBookings(
                        block.tenantId(),
                        block.professionalId(),
                        block.start(),
                        block.end(),
                        clock.instant()
                );

        for (ProtectedBooking booking : conflictingBookings) {

            validateBookingScope(
                    block,
                    booking
            );
        }

        List<UUID> affectedBookingIds =
                conflictingBookings.stream()
                        .map(ProtectedBooking::bookingId)
                        .distinct()
                        .toList();

        if (!affectedBookingIds.isEmpty()) {

            throw new TimeBlockBookingConflictException(
                    affectedBookingIds
            );
        }
    }

    private void validateBookingScope(
            TimeBlock block,
            ProtectedBooking booking
    ) {

        if (!block.tenantId().equals(
                booking.tenantId()
        )) {

            throw new IllegalStateException(
                    "Agendamento pertence a outro tenant."
            );
        }

        if (block.professionalId() != null
                && !block.professionalId().equals(
                booking.professionalId()
        )) {

            throw new IllegalStateException(
                    "Agendamento pertence a outro profissional."
            );
        }
    }
}
