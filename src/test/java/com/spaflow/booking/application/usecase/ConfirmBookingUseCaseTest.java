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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ConfirmBookingUseCaseTest {

    private static final Instant DATABASE_NOW = Instant.parse("2026-12-01T12:00:00.123456Z");

    private static final Instant CONFIRMED_AT = DATABASE_NOW.plusNanos(100_000);

    @Mock
    private BookingRepositoryPort repository;

    @Mock
    private DatabaseTimePort databaseTime;

    @Mock
    private RecordBookingStatusHistoryUseCase historyUseCase;

    @Mock
    private ScheduleLockPort scheduleLock;

    @Mock
    private Booking pending;

    @Mock
    private Booking confirmed;

    private ConfirmBookingUseCase useCase;

    private UUID tenantId;
    private UUID bookingId;
    private UUID changedBy;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();
        bookingId = UUID.randomUUID();
        changedBy = UUID.randomUUID();

        useCase = new ConfirmBookingUseCase(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldConfirmUsingDatabaseTimestampAndExplicitActor() {

        prepareValidPending();

        when(repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(CONFIRMED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(confirmed));

        Booking result = execute();

        assertSame(confirmed, result);

        InOrder order = inOrder(
                scheduleLock,
                repository,
                databaseTime,
                historyUseCase
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(tenantId, bookingId);

        order.verify(databaseTime).now();

        order.verify(repository)
                .confirmPendingIfNotExpired(
                        tenantId,
                        bookingId
                );

        order.verify(historyUseCase)
                .executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        BookingActor.admin(changedBy),
                        null,
                        CONFIRMED_AT
                );

        order.verify(repository)
                .findById(tenantId, bookingId);

        order.verifyNoMoreInteractions();

        verifyNoMoreInteractions(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldRejectMissingTenantBeforeAcquiringLocks() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.execute(
                        null,
                        bookingId,
                        changedBy
                )
        );

        verifyNoInteractions(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldRejectMissingBookingBeforeAcquiringLocks() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.execute(
                        tenantId,
                        null,
                        changedBy
                )
        );

        verifyNoInteractions(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldRejectMissingAdministrativeActor() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        null
                )
        );

        verifyNoInteractions(
                repository,
                databaseTime,
                historyUseCase,
                scheduleLock
        );
    }

    @Test
    void shouldRejectBookingNotFoundWithinTenant() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                this::execute
        );

        InOrder order = inOrder(
                scheduleLock,
                repository
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(
                        tenantId,
                        bookingId
                );

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verifyNoMoreInteractions(repository);
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingStatus.class,
            names = "PENDING_CONFIRMATION",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonPendingBooking(
            BookingStatus status
    ) {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(pending));

        when(pending.status()).thenReturn(status);

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoInteractions(
                databaseTime,
                historyUseCase
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectMissingExpirationDeadline() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(null);

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectExpiredBooking() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(
                        DATABASE_NOW.minusNanos(1_000)
                );

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectBookingAtExactExpirationDeadline() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(DATABASE_NOW);

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectBookingThatAlreadyStarted() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(
                        DATABASE_NOW.plusSeconds(300)
                );

        when(pending.start())
                .thenReturn(
                        DATABASE_NOW.minusSeconds(60)
                );

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectBookingAtExactStartTime() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(
                        DATABASE_NOW.plusSeconds(300)
                );

        when(pending.start())
                .thenReturn(DATABASE_NOW);

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verifyNoMutation();
    }

    @Test
    void shouldRejectWhenDatabaseConditionalUpdateFails() {

        prepareValidPending();

        when(repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingConflictException.class,
                this::execute
        );

        verify(repository)
                .confirmPendingIfNotExpired(
                        tenantId,
                        bookingId
                );

        verifyNoInteractions(historyUseCase);

        verify(repository, never())
                .findById(any(), any());
    }

    @Test
    void shouldPropagateDatabaseTimeFailure() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(pending));

        when(pending.status())
                .thenReturn(
                        BookingStatus.PENDING_CONFIRMATION
                );

        IllegalStateException failure =
                new IllegalStateException(
                        "Relógio do banco indisponível."
                );

        when(databaseTime.now())
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        this::execute
                )
        );

        verifyNoMutation();
    }

    @Test
    void shouldPropagateHistoryFailureWithoutReloadingBooking() {

        prepareValidPending();

        when(repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(CONFIRMED_AT));

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha ao persistir histórico."
                );

        doThrow(failure)
                .when(historyUseCase)
                .executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        BookingActor.admin(changedBy),
                        null,
                        CONFIRMED_AT
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        this::execute
                )
        );

        verify(repository, never())
                .findById(any(), any());
    }

    @Test
    void shouldRejectWhenPersistedBookingCannotBeReloaded() {

        prepareValidPending();

        when(repository.confirmPendingIfNotExpired(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(CONFIRMED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                this::execute
        );

        verify(historyUseCase)
                .executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        BookingActor.admin(changedBy),
                        null,
                        CONFIRMED_AT
                );
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private Booking execute() {

        return useCase.execute(
                tenantId,
                bookingId,
                changedBy
        );
    }

    private void preparePending() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(pending));

        when(pending.status())
                .thenReturn(
                        BookingStatus.PENDING_CONFIRMATION
                );

        when(databaseTime.now())
                .thenReturn(DATABASE_NOW);
    }

    private void prepareValidPending() {

        preparePending();

        when(pending.expiresAt())
                .thenReturn(
                        DATABASE_NOW.plusSeconds(300)
                );

        when(pending.start())
                .thenReturn(
                        DATABASE_NOW.plusSeconds(3600)
                );
    }

    private void verifyNoMutation() {

        verify(repository, never())
                .confirmPendingIfNotExpired(
                        any(),
                        any()
                );

        verify(repository, never())
                .findById(any(), any());

        verifyNoInteractions(historyUseCase);
    }
}
