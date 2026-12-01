package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CancelBookingUseCaseTest {

    private static final Instant DATABASE_TIME = Instant.parse("2026-12-01T12:00:00.123456Z");

    private static final Instant CANCELLED_AT = DATABASE_TIME.plusMillis(20);

    @Mock
    private BookingRepositoryPort repository;

    @Mock
    private DatabaseTimePort databaseTime;

    @Mock
    private RecordBookingStatusHistoryUseCase historyUseCase;

    @Mock
    private BookingPolicyRepositoryPort bookingPolicyRepository;

    @Mock
    private RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    @InjectMocks
    private CancelBookingUseCase useCase;

    private UUID tenantId;

    private UUID bookingId;

    private UUID actorId;

    private Booking booking;

    private BookingPolicy policy;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        bookingId = UUID.randomUUID();

        actorId = UUID.randomUUID();

        booking = mock(Booking.class);

        policy = BookingPolicy.defaults();
    }

    @Test
    void shouldCancelConfirmedBookingUsingDatabaseTimestamp() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plus(7, ChronoUnit.DAYS)
        );

        Booking cancelled = mock(Booking.class);

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(cancelled));

        Booking result = useCase.execute(
                tenantId,
                bookingId,
                actorId
        );

        assertSame(cancelled, result);

        verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                CANCELLED_AT
        );

        verify(overrideAuditUseCase).execute(
                tenantId,
                bookingId,
                actorId,
                "CANCEL",
                BookingPolicyOverride.none()
        );
    }

    @Test
    void shouldCancelValidPendingBooking() {

        prepareBooking(
                BookingStatus.PENDING_CONFIRMATION,
                DATABASE_TIME.plus(7, ChronoUnit.DAYS)
        );

        when(booking.expiresAt())
                .thenReturn(DATABASE_TIME.plusSeconds(300));

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        useCase.execute(
                tenantId,
                bookingId,
                actorId
        );

        verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                CANCELLED_AT
        );
    }

    @Test
    void shouldRejectExpiredPendingBooking() {

        prepareBooking(
                BookingStatus.PENDING_CONFIRMATION,
                null
        );

        when(booking.expiresAt())
                .thenReturn(DATABASE_TIME);

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectCancellationAfterAppointmentStarts() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME
        );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectCancellationWithinMinimumNotice() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(1)
        );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectAlreadyCancelledBooking() {

        prepareBooking(
                BookingStatus.CANCELLED,
                null
        );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectWhenDatabaseRefusesCancellation() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plus(7, ChronoUnit.DAYS)
        );

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );

        verify(repository, never()).findById(
                any(),
                any()
        );
    }

    @Test
    void shouldReadDatabaseTimeAfterLockingBooking() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plus(7, ChronoUnit.DAYS)
        );

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        useCase.execute(
                tenantId,
                bookingId,
                actorId
        );

        var order = inOrder(
                repository,
                bookingPolicyRepository,
                databaseTime,
                historyUseCase,
                overrideAuditUseCase
        );

        order.verify(repository).findByIdForUpdate(
                tenantId,
                bookingId
        );

        order.verify(bookingPolicyRepository)
                .findByTenantId(tenantId);

        order.verify(databaseTime).now();

        order.verify(repository).cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        );

        order.verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                CANCELLED_AT
        );

        order.verify(overrideAuditUseCase).execute(
                tenantId,
                bookingId,
                actorId,
                "CANCEL",
                BookingPolicyOverride.none()
        );

        order.verify(repository).findById(
                tenantId,
                bookingId
        );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldRejectBookingFromAnotherTenantOrMissingBooking() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        verifyNoInteractions(
                databaseTime,
                bookingPolicyRepository,
                historyUseCase,
                overrideAuditUseCase
        );

        verify(repository, never()).cancelIfAllowed(
                any(),
                any(),
                any(),
                anyInt()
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
                bookingPolicyRepository,
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldAllowAuthorizedOverrideWithinMinimumNotice() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME.plusSeconds(3600)
        );

        BookingPolicyOverride override =
                BookingPolicyOverride.authorized(
                        "Cancelamento autorizado pela gerência"
                );

        Booking cancelled = mock(Booking.class);

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                0
        )).thenReturn(Optional.of(CANCELLED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(cancelled));

        Booking result = useCase.execute(
                tenantId,
                bookingId,
                actorId,
                override
        );

        assertSame(cancelled, result);

        verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                CANCELLED_AT
        );

        verify(overrideAuditUseCase).execute(
                tenantId,
                bookingId,
                actorId,
                "CANCEL",
                override
        );
    }

    @Test
    void shouldRejectAuthorizedOverrideAfterAppointmentStarts() {

        prepareBooking(
                BookingStatus.CONFIRMED,
                DATABASE_TIME
        );

        BookingPolicyOverride override =
                BookingPolicyOverride.authorized(
                        "Solicitação excepcional"
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId,
                        override
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldRejectAuthorizedOverrideForExpiredPendingBooking() {

        prepareBooking(
                BookingStatus.PENDING_CONFIRMATION,
                null
        );

        when(booking.expiresAt())
                .thenReturn(DATABASE_TIME);

        BookingPolicyOverride override =
                BookingPolicyOverride.authorized(
                        "Solicitação excepcional"
                );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId,
                        override
                )
        );

        assertNoMutation();
    }

    @Test
    void shouldUseDefaultPolicyWhenTenantHasNoCustomPolicy() {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        when(booking.status())
                .thenReturn(BookingStatus.CONFIRMED);

        when(booking.start())
                .thenReturn(
                        DATABASE_TIME.plus(7, ChronoUnit.DAYS)
                );

        when(databaseTime.now())
                .thenReturn(DATABASE_TIME);

        when(bookingPolicyRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.empty());

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(CANCELLED_AT));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        useCase.execute(
                tenantId,
                bookingId,
                actorId
        );

        verify(repository).cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                12
        );

        verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                CANCELLED_AT
        );
    }

    @Test
    void shouldAllowCancellationAtExactMinimumNoticeBoundary() {

        Instant start = DATABASE_TIME.plus(
                policy.minimumCancellationNoticeHours(),
                ChronoUnit.HOURS
        );

        prepareBooking(
                BookingStatus.CONFIRMED,
                start
        );

        when(repository.cancelIfAllowed(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                policy.minimumCancellationNoticeHours()
        )).thenReturn(Optional.of(DATABASE_TIME));

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        useCase.execute(
                tenantId,
                bookingId,
                actorId
        );

        verify(historyUseCase).executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.admin(actorId),
                null,
                DATABASE_TIME
        );
    }

    @Test
    void shouldRejectCancellationOneMicrosecondAfterNoticeBoundary() {

        Instant start = DATABASE_TIME.plus(
                policy.minimumCancellationNoticeHours(),
                ChronoUnit.HOURS
        ).minus(1, ChronoUnit.MICROS);

        prepareBooking(
                BookingStatus.CONFIRMED,
                start
        );

        assertThrows(
                BookingConflictException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        actorId
                )
        );

        assertNoMutation();
    }

    private void prepareBooking(
            BookingStatus status,
            Instant start
    ) {

        when(repository.findByIdForUpdate(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(booking));

        when(booking.status()).thenReturn(status);

        if (start != null) {

            when(booking.start()).thenReturn(start);
        }

        when(bookingPolicyRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.of(policy));

        when(databaseTime.now())
                .thenReturn(DATABASE_TIME);
    }

    private void assertNoMutation() {

        verify(repository, never()).cancelIfAllowed(
                any(),
                any(),
                any(),
                anyInt()
        );

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }
}
