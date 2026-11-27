package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RescheduleBookingUseCaseTest {

    private static final long EXPECTED_SCHEDULE_REVISION = 3L;

    @Mock
    private BookingRepositoryPort repository;

    @Mock
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Mock
    private TenantTimezonePort timezonePort;

    @Mock
    private RecordBookingRescheduleHistoryUseCase historyUseCase;

    private RescheduleBookingUseCase useCase;

    private final Clock clock = Clock.fixed(
            Instant.parse("2026-11-20T12:00:00Z"),
            ZoneId.of("UTC")
    );

    private final UUID tenantId = UUID.randomUUID();
    private final UUID bookingId = UUID.randomUUID();
    private final UUID changedBy = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();

    private final Instant requestedStart = Instant.parse("2026-11-23T18:00:00Z");

    private final Instant previousStart = Instant.parse("2026-11-23T13:00:00Z");

    private final Instant previousEnd = Instant.parse("2026-11-23T14:15:00Z");

    private final Instant newEnd = Instant.parse("2026-11-23T19:15:00Z");

    private final Instant previousUpdatedAt = Instant.parse("2026-11-19T12:00:00Z");

    @Mock
    private ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings;

    @Mock
    private BookingPolicyRepositoryPort bookingPolicyRepository;

    @Mock
    private RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    @Mock
    private ScheduleLockPort scheduleLock;

    @BeforeEach
    void setUp() {

        BookingRescheduleService rescheduleService =
                new BookingRescheduleService(
                        repository,
                        findAvailableSlots,
                        timezonePort,
                        historyUseCase,
                        expireProfessionalPendingBookings
                );

        useCase = new RescheduleBookingUseCase(
                repository,
                bookingPolicyRepository,
                rescheduleService,
                overrideAuditUseCase,
                clock,
                scheduleLock
        );
    }

    @Test
    void shouldRejectRescheduleWhenSlotIsUnavailable() {

        prepareBooking();

        when(findAvailableSlots.execute(
                eq(tenantId),
                eq(professionalId),
                any(),
                eq(75),
                eq(0),
                eq(0),
                eq(15),
                eq(bookingId)
        )).thenReturn(List.of());

        assertThrows(
                BookingConflictException.class,
                () -> executeReschedule()
        );

        verify(repository, never())
                .updateScheduleIfCurrent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyLong(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectWhenBookingDoesNotExist() {

        when(repository.findById(tenantId, bookingId))
                .thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                () -> executeReschedule()
        );

        verifyNoInteractions(
                findAvailableSlots,
                timezonePort,
                historyUseCase
        );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters() {

        String reason = "A".repeat(501);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        requestedStart,
                        changedBy,
                        reason
                )
        );

        verifyNoInteractions(
                repository,
                findAvailableSlots,
                timezonePort,
                historyUseCase
        );
    }

    @Test
    void shouldRejectConcurrentScheduleUpdate() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);
        prepareAvailableSlot();

        when(repository.updateScheduleIfCurrent(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(previousStart),
                eq(previousUpdatedAt),
                eq(EXPECTED_SCHEDULE_REVISION),
                eq(requestedStart),
                eq(newEnd),
                eq(requestedStart),
                eq(newEnd),
                eq(clock.instant())
        )).thenReturn(false);

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                () -> executeReschedule()
        );

        assertTrue(
                exception.getMessage().contains(
                        "alterado por outra operação"
                )
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldPropagateExceptionWhenHistoryFails() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);
        prepareHistory(current);
        prepareAvailableSlot();

        when(repository.updateScheduleIfCurrent(
                eq(tenantId),
                eq(bookingId),
                any(),
                any(),
                any(),
                anyLong(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(true);

        doThrow(new IllegalStateException(
                "Falha simulada na auditoria"
        )).when(historyUseCase).execute(
                eq(tenantId),
                eq(bookingId),
                eq(previousStart),
                eq(previousEnd),
                eq(requestedStart),
                eq(newEnd),
                eq(changedBy),
                eq("Cliente solicitou reagendamento")
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> executeReschedule()
        );

        assertEquals(
                "Falha simulada na auditoria",
                exception.getMessage()
        );

        verify(historyUseCase).execute(
                eq(tenantId),
                eq(bookingId),
                eq(previousStart),
                eq(previousEnd),
                eq(requestedStart),
                eq(newEnd),
                eq(changedBy),
                eq("Cliente solicitou reagendamento")
        );
    }

    @Test
    void shouldRescheduleAndRecordHistorySuccessfully() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);
        prepareHistory(current);
        prepareAvailableSlot();

        when(repository.updateScheduleIfCurrent(
                eq(tenantId),
                eq(bookingId),
                any(),
                any(),
                any(),
                anyLong(),
                any(),
                any(),
                any(),
                any(),
                any()
        )).thenReturn(true);

        Booking result = executeReschedule();

        verify(expireProfessionalPendingBookings).execute(
                eq(tenantId),
                eq(professionalId),
                eq(requestedStart),
                eq(newEnd)
        );

        assertNotNull(result);
        assertEquals(requestedStart, result.start());
        assertEquals(newEnd, result.end());

        verify(repository).updateScheduleIfCurrent(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(previousStart),
                eq(previousUpdatedAt),
                eq(EXPECTED_SCHEDULE_REVISION),
                eq(requestedStart),
                eq(newEnd),
                eq(requestedStart),
                eq(newEnd),
                eq(clock.instant())
        );

        verify(historyUseCase).execute(
                eq(tenantId),
                eq(bookingId),
                eq(previousStart),
                eq(previousEnd),
                eq(requestedStart),
                eq(newEnd),
                eq(changedBy),
                eq("Cliente solicitou reagendamento")
        );
    }

    private Booking executeReschedule() {
        return useCase.execute(
                tenantId,
                bookingId,
                requestedStart,
                changedBy,
                "Cliente solicitou reagendamento"
        );
    }

    private Booking prepareBooking() {

        Booking current = mock(Booking.class);
        Booking updated = mock(Booking.class);

        when(repository.findById(tenantId, bookingId))
                .thenReturn(Optional.of(current));

        when(bookingPolicyRepository.findByTenantId(tenantId))
                .thenReturn(Optional.of(BookingPolicy.defaults()));

        when(current.start())
                .thenReturn(previousStart);

        when(current.reschedule(
                requestedStart,
                clock.instant()
        )).thenReturn(updated);

        when(current.professionalId())
                .thenReturn(professionalId);

        when(current.durationMinutesSnapshot())
                .thenReturn(75);

        when(timezonePort.timezone(tenantId))
                .thenReturn(ZoneId.of("America/Sao_Paulo"));

        when(updated.occupiedStart())
                .thenReturn(requestedStart);

        when(updated.occupiedEnd())
                .thenReturn(newEnd);

        return current;
    }

    private void prepareScheduleUpdate(Booking current) {

        Booking updated = current.reschedule(
                requestedStart,
                clock.instant()
        );

        when(current.status())
                .thenReturn(BookingStatus.PENDING_CONFIRMATION);

        when(current.start())
                .thenReturn(previousStart);

        when(current.updatedAt())
                .thenReturn(previousUpdatedAt);

        when(current.scheduleRevision())
                .thenReturn(EXPECTED_SCHEDULE_REVISION);

        when(updated.start())
                .thenReturn(requestedStart);

        when(updated.end())
                .thenReturn(newEnd);
    }

    private void prepareHistory(Booking current) {

        when(current.end())
                .thenReturn(previousEnd);
    }

    private void prepareAvailableSlot() {

        AvailableSlot slot = mock(AvailableSlot.class);

        when(slot.start()).thenReturn(
                requestedStart.atZone(
                        ZoneId.of("America/Sao_Paulo")
                ).toOffsetDateTime()
        );

        when(findAvailableSlots.execute(
                eq(tenantId),
                eq(professionalId),
                any(),
                eq(75),
                eq(0),
                eq(0),
                eq(15),
                eq(bookingId)
        )).thenReturn(List.of(slot));
    }
}
