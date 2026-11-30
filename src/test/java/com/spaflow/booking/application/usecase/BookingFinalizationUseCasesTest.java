
package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BookingFinalizationUseCasesTest {

    private BookingRepositoryPort repository;

    private RecordBookingStatusHistoryUseCase historyUseCase;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID bookingId = UUID.randomUUID();
    private final UUID changedBy = UUID.randomUUID();

    private final Instant start = Instant.parse("2026-11-23T13:00:00Z");

    private final Instant end = Instant.parse("2026-11-23T14:00:00Z");

    private ScheduleLockPort scheduleLock;

    @BeforeEach
    void setUp() {

        repository = mock(BookingRepositoryPort.class);

        historyUseCase = mock(RecordBookingStatusHistoryUseCase.class);

        scheduleLock = mock(ScheduleLockPort.class);
    }

    @Test
    void shouldCompleteAfterServiceEnds() {

        Clock clock = fixedClock("2026-11-23T14:01:00Z");

        Booking confirmed = booking(BookingStatus.CONFIRMED);

        Booking completed = booking(BookingStatus.COMPLETED);

        when(repository.findById(tenantId, bookingId))
                .thenReturn(Optional.of(confirmed))
                .thenReturn(Optional.of(completed));

        when(repository.updateStatusIfCurrentAndTimeReached(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.CONFIRMED),
                eq(BookingStatus.COMPLETED),
                eq(end)
        )).thenReturn(true);

        CompleteBookingUseCase useCase =
                new CompleteBookingUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        Booking result = useCase.execute(
                tenantId,
                bookingId,
                changedBy
        );

        assertEquals(
                BookingStatus.COMPLETED,
                result.status()
        );

        InOrder order = inOrder(
                scheduleLock,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findById(tenantId, bookingId);

        order.verify(repository)
                .updateStatusIfCurrentAndTimeReached(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.COMPLETED,
                        end
                );

        order.verify(historyUseCase).execute(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.COMPLETED,
                changedBy,
                null
        );

        order.verify(repository)
                .findById(tenantId, bookingId);

        verifyNoMoreInteractions(
                scheduleLock,
                repository,
                historyUseCase
        );
    }

    @Test
    void shouldRejectCompletionBeforeServiceEnds() {

        Clock clock = fixedClock(
                "2026-11-23T13:30:00Z"
        );

        when(repository.findById(tenantId, bookingId))
                .thenReturn(
                        Optional.of(
                                booking(BookingStatus.CONFIRMED)
                        )
                );

        CompleteBookingUseCase useCase =
                new CompleteBookingUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verify(repository, never())
                .updateStatusIfCurrentAndTimeReached(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldMarkNoShowAfterGracePeriod() {

        Clock clock = fixedClock("2026-11-23T13:16:00Z");

        when(repository.findById(tenantId, bookingId))
                .thenReturn(Optional.of(booking(BookingStatus.CONFIRMED)))
                .thenReturn(Optional.of(booking(BookingStatus.NO_SHOW)));

        when(repository.updateStatusIfCurrentAndTimeReached(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.CONFIRMED),
                eq(BookingStatus.NO_SHOW),
                eq(start.plusSeconds(15 * 60L))
        )).thenReturn(true);

        MarkBookingNoShowUseCase useCase =
                new MarkBookingNoShowUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        Booking result = useCase.execute(
                tenantId,
                bookingId,
                changedBy
        );

        assertEquals(
                BookingStatus.NO_SHOW,
                result.status()
        );

        InOrder order = inOrder(
                scheduleLock,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findById(tenantId, bookingId);

        order.verify(repository)
                .updateStatusIfCurrentAndTimeReached(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.NO_SHOW,
                        start.plusSeconds(15 * 60L)
                );

        order.verify(historyUseCase).execute(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.NO_SHOW,
                changedBy,
                null
        );

        order.verify(repository)
                .findById(tenantId, bookingId);

        verifyNoMoreInteractions(
                scheduleLock,
                repository,
                historyUseCase
        );
    }

    @Test
    void shouldRejectNoShowBeforeGracePeriod() {

        Clock clock = fixedClock(
                "2026-11-23T13:10:00Z"
        );

        when(repository.findById(tenantId, bookingId))
                .thenReturn(
                        Optional.of(
                                booking(BookingStatus.CONFIRMED)
                        )
                );

        MarkBookingNoShowUseCase useCase =
                new MarkBookingNoShowUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectConcurrentCompletion() {

        Clock clock = fixedClock(
                "2026-11-23T14:30:00Z"
        );

        when(repository.findById(tenantId, bookingId))
                .thenReturn(
                        Optional.of(
                                booking(BookingStatus.CONFIRMED)
                        )
                );

        when(repository.updateStatusIfCurrentAndTimeReached(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.CONFIRMED),
                eq(BookingStatus.COMPLETED),
                eq(end)
        )).thenReturn(false);

        CompleteBookingUseCase useCase =
                new CompleteBookingUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectConcurrentNoShow() {

        Clock clock = fixedClock(
                "2026-11-23T13:30:00Z"
        );

        when(repository.findById(tenantId, bookingId))
                .thenReturn(
                        Optional.of(
                                booking(BookingStatus.CONFIRMED)
                        )
                );

        when(repository.updateStatusIfCurrentAndTimeReached(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.CONFIRMED),
                eq(BookingStatus.NO_SHOW),
                eq(start.plusSeconds(15 * 60L))
        )).thenReturn(false);

        MarkBookingNoShowUseCase useCase =
                new MarkBookingNoShowUseCase(
                        repository,
                        clock,
                        historyUseCase,
                        scheduleLock
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(historyUseCase);
    }

    private Clock fixedClock(String instant) {
        return Clock.fixed(
                Instant.parse(instant),
                ZoneOffset.UTC
        );
    }

    private Booking booking(BookingStatus status) {
        return new Booking(
                bookingId,
                tenantId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                start,
                end,
                start,
                end,
                status,
                "Massagem relaxante",
                60,
                0,
                0,
                new BigDecimal("150.00"),
                null,
                Instant.parse("2026-11-20T12:30:00Z"),
                Instant.parse("2026-11-20T12:00:00Z"),
                Instant.parse("2026-11-20T12:00:00Z")
        );
    }
}
