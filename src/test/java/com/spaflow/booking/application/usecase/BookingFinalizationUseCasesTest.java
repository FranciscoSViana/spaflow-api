package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class BookingFinalizationUseCasesTest {

    private BookingRepositoryPort repository;

    private DatabaseTimePort databaseTime;

    private RecordBookingStatusHistoryUseCase historyUseCase;

    private ScheduleLockPort scheduleLock;

    private CompleteBookingUseCase complete;

    private MarkBookingNoShowUseCase noShow;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final UUID changedBy = UUID.randomUUID();

    private final UUID customerId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final UUID serviceId = UUID.randomUUID();

    private final Instant start = Instant.parse("2026-11-23T13:00:00Z");

    private final Instant end = Instant.parse("2026-11-23T14:00:00Z");

    private final Instant graceBoundary = start.plusSeconds(15 * 60L);

    private final Instant createdAt = Instant.parse("2026-11-20T12:00:00Z");

    @BeforeEach
    void setUp() {

        repository = mock(BookingRepositoryPort.class);

        databaseTime = mock(DatabaseTimePort.class);

        historyUseCase =
                mock(RecordBookingStatusHistoryUseCase.class);

        scheduleLock = mock(ScheduleLockPort.class);

        complete = new CompleteBookingUseCase(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );

        noShow = new MarkBookingNoShowUseCase(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldCompleteAfterServiceEnds() {

        assertSuccessfulCompletion(
                end.plusSeconds(60)
        );
    }

    @Test
    void shouldCompleteExactlyAtServiceEnd() {

        assertSuccessfulCompletion(end);
    }

    @Test
    void shouldRejectCompletionBeforeServiceEnds() {

        prepareConfirmedBooking();

        when(databaseTime.now())
                .thenReturn(end.minusSeconds(1));

        assertThrows(
                BookingConflictException.class,
                () -> complete.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verify(repository, never())
                .completeIfAllowed(any(), any());

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldMarkNoShowAfterGracePeriod() {

        assertSuccessfulNoShow(
                graceBoundary.plusSeconds(60)
        );
    }

    @Test
    void shouldMarkNoShowExactlyAtGraceBoundary() {

        assertSuccessfulNoShow(graceBoundary);
    }

    @Test
    void shouldRejectNoShowBeforeGracePeriod() {

        prepareConfirmedBooking();

        when(databaseTime.now())
                .thenReturn(graceBoundary.minusSeconds(1));

        assertThrows(
                BookingConflictException.class,
                () -> noShow.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verify(repository, never())
                .markNoShowIfAllowed(any(), any());

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectConcurrentCompletion() {

        prepareConfirmedBooking();

        when(databaseTime.now())
                .thenReturn(end.plusSeconds(60));

        when(repository.completeIfAllowed(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingConflictException.class,
                () -> complete.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(historyUseCase);

        verify(repository, never())
                .findById(any(), any());
    }

    @Test
    void shouldRejectConcurrentNoShow() {

        prepareConfirmedBooking();

        when(databaseTime.now())
                .thenReturn(graceBoundary.plusSeconds(60));

        when(repository.markNoShowIfAllowed(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingConflictException.class,
                () -> noShow.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(historyUseCase);

        verify(repository, never())
                .findById(any(), any());
    }

    @Test
    void shouldRejectCompletionWithoutAdministrator() {

        assertThrows(
                NullPointerException.class,
                () -> complete.execute(
                        tenantId,
                        bookingId,
                        null
                )
        );

        verifyNoInteractions(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );
    }

    @Test
    void shouldRejectNoShowWithoutAdministrator() {

        assertThrows(
                NullPointerException.class,
                () -> noShow.execute(
                        tenantId,
                        bookingId,
                        null
                )
        );

        verifyNoInteractions(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );
    }

    @Test
    void shouldRejectCompletionForMissingBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                () -> complete.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verify(scheduleLock).acquire(tenantId);

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verify(repository, never())
                .completeIfAllowed(any(), any());
    }

    @Test
    void shouldRejectNoShowForMissingBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                () -> noShow.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verify(scheduleLock).acquire(tenantId);

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verify(repository, never())
                .markNoShowIfAllowed(any(), any());
    }

    @Test
    void shouldRejectCompletionForCancelledBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(
                booking(
                        BookingStatus.CANCELLED,
                        createdAt
                )
        ));

        assertThrows(
                BookingConflictException.class,
                () -> complete.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verify(repository, never())
                .completeIfAllowed(any(), any());
    }

    @Test
    void shouldRejectNoShowForCompletedBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(
                booking(
                        BookingStatus.COMPLETED,
                        end
                )
        ));

        assertThrows(
                BookingConflictException.class,
                () -> noShow.execute(
                        tenantId,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verify(repository, never())
                .markNoShowIfAllowed(any(), any());
    }

    private void assertSuccessfulCompletion(
            Instant validationTime
    ) {

        prepareConfirmedBooking();

        // O instante da atualização pode ser
        // posterior ao instante da validação.
        Instant persistedAt =
                validationTime.plusMillis(250);

        Booking completed = booking(
                BookingStatus.COMPLETED,
                persistedAt
        );

        when(databaseTime.now())
                .thenReturn(validationTime);

        when(repository.completeIfAllowed(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(persistedAt));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(completed));

        Booking result = complete.execute(
                tenantId,
                bookingId,
                changedBy
        );

        assertEquals(completed, result);

        InOrder order = inOrder(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(
                        tenantId,
                        bookingId
                );

        order.verify(databaseTime).now();

        order.verify(repository)
                .completeIfAllowed(
                        tenantId,
                        bookingId
                );

        order.verify(historyUseCase)
                .executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.COMPLETED,
                        BookingActor.admin(changedBy),
                        null,
                        persistedAt
                );

        order.verify(repository)
                .findById(
                        tenantId,
                        bookingId
                );

        verifyNoMoreInteractions(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );
    }

    private void assertSuccessfulNoShow(
            Instant validationTime
    ) {

        prepareConfirmedBooking();

        Instant persistedAt =
                validationTime.plusMillis(250);

        Booking marked = booking(
                BookingStatus.NO_SHOW,
                persistedAt
        );

        when(databaseTime.now())
                .thenReturn(validationTime);

        when(repository.markNoShowIfAllowed(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(persistedAt));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(marked));

        Booking result = noShow.execute(
                tenantId,
                bookingId,
                changedBy
        );

        assertEquals(marked, result);

        InOrder order = inOrder(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(
                        tenantId,
                        bookingId
                );

        order.verify(databaseTime).now();

        order.verify(repository)
                .markNoShowIfAllowed(
                        tenantId,
                        bookingId
                );

        order.verify(historyUseCase)
                .executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.NO_SHOW,
                        BookingActor.admin(changedBy),
                        null,
                        persistedAt
                );

        order.verify(repository)
                .findById(
                        tenantId,
                        bookingId
                );

        verifyNoMoreInteractions(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );
    }

    private void prepareConfirmedBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(
                booking(
                        BookingStatus.CONFIRMED,
                        createdAt
                )
        ));
    }

    private Booking booking(
            BookingStatus status,
            Instant updatedAt
    ) {

        return new Booking(
                bookingId,
                tenantId,
                customerId,
                professionalId,
                serviceId,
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
                Instant.parse(
                        "2026-11-20T12:30:00Z"
                ),
                createdAt,
                updatedAt,
                0L
        );
    }
}
