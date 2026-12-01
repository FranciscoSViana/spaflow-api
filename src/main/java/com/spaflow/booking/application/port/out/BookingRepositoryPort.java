package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BookingRepositoryPort {

    Booking save(Booking booking);

    Optional<Booking> findById(
            UUID tenantId,
            UUID bookingId
    );

    boolean customerExists(
            UUID tenantId,
            UUID customerId
    );

    Optional<ServiceSnapshot> findServiceSnapshot(
            UUID tenantId,
            UUID professionalId,
            UUID serviceId
    );

    List<Booking> findAll(
            UUID tenantId,
            UUID customerId,
            UUID professionalId,
            BookingStatus status,
            Instant from,
            Instant to
    );

    boolean updateStatusIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            BookingStatus newStatus,
            Instant updatedAt
    );

    boolean updateScheduleIfCurrent(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            Instant expectedStart,
            Instant expectedUpdatedAt,
            long expectedScheduleRevision,
            Instant newStart,
            Instant newEnd,
            Instant newOccupiedStart,
            Instant newOccupiedEnd,
            Instant updatedAt
    );

    Optional<Instant> confirmPendingIfNotExpired(
            UUID tenantId,
            UUID bookingId
    );

    Optional<Instant> cancelIfAllowed(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            int minimumCancellationNoticeHours
    );

    boolean updateStatusIfCurrentAndTimeReached(
            UUID tenantId,
            UUID bookingId,
            BookingStatus expectedStatus,
            BookingStatus newStatus,
            Instant allowedAt
    );

    Optional<Booking> findByIdForUpdate(
            UUID tenantId,
            UUID bookingId
    );
}
