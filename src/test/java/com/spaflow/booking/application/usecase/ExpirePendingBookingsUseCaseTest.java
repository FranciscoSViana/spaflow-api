package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpirePendingBookingsUseCaseTest {

    private static final String EXPIRATION_REASON = "Prazo de confirmação expirado automaticamente.";

    private static final Instant EXPIRED_AT = Instant.parse("2026-12-01T12:00:00.123456Z");

    @Mock
    private BookingExpirationRepositoryPort repository;

    @Mock
    private RecordBookingStatusHistoryUseCase historyUseCase;

    private ExpirePendingBookingsUseCase useCase;

    @BeforeEach
    void setUp() {

        useCase = new ExpirePendingBookingsUseCase(
                repository,
                historyUseCase
        );
    }

    @Test
    void shouldExpirePendingBookingAndRecordHistory() {

        UUID tenantId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                bookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        int expired = useCase.execute(100);

        assertEquals(1, expired);

        verify(repository).findDueForUpdate(100);

        verify(repository).expireIfDue(
                tenantId,
                bookingId
        );

        verifyHistory(tenantId, bookingId);
    }

    @Test
    void shouldNotRecordHistoryWhenUpdateFails() {

        UUID tenantId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                bookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        int expired = useCase.execute(100);

        assertEquals(0, expired);

        verify(repository).expireIfDue(
                tenantId,
                bookingId
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldReturnZeroWhenThereAreNoExpiredBookings() {

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of());

        int expired = useCase.execute(100);

        assertEquals(0, expired);

        verify(repository).findDueForUpdate(100);

        verify(repository, never()).expireIfDue(
                any(UUID.class),
                any(UUID.class)
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectInvalidBatchSize() {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(-1)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(501)
        );

        verifyNoInteractions(
                repository,
                historyUseCase
        );
    }

    @Test
    void shouldAcceptMinimumBatchSize() {

        when(repository.findDueForUpdate(1))
                .thenReturn(List.of());

        int expired = useCase.execute(1);

        assertEquals(0, expired);

        verify(repository).findDueForUpdate(1);

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldAcceptMaximumBatchSize() {

        when(repository.findDueForUpdate(500))
                .thenReturn(List.of());

        int expired = useCase.execute(500);

        assertEquals(0, expired);

        verify(repository).findDueForUpdate(500);

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldExpireMultipleBookings() {

        UUID tenantId = UUID.randomUUID();

        UUID firstBookingId = UUID.randomUUID();
        UUID secondBookingId = UUID.randomUUID();
        UUID thirdBookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                firstBookingId
                        ),
                        new ExpiredBookingCandidate(
                                tenantId,
                                secondBookingId
                        ),
                        new ExpiredBookingCandidate(
                                tenantId,
                                thirdBookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                firstBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        when(repository.expireIfDue(
                tenantId,
                secondBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        when(repository.expireIfDue(
                tenantId,
                thirdBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        int expired = useCase.execute(100);

        assertEquals(3, expired);

        verifyHistory(tenantId, firstBookingId);
        verifyHistory(tenantId, secondBookingId);
        verifyHistory(tenantId, thirdBookingId);

        verifyNoMoreInteractions(historyUseCase);
    }

    @Test
    void shouldCountOnlySuccessfullyExpiredBookings() {

        UUID tenantId = UUID.randomUUID();

        UUID firstBookingId = UUID.randomUUID();
        UUID secondBookingId = UUID.randomUUID();
        UUID thirdBookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                firstBookingId
                        ),
                        new ExpiredBookingCandidate(
                                tenantId,
                                secondBookingId
                        ),
                        new ExpiredBookingCandidate(
                                tenantId,
                                thirdBookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                firstBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        when(repository.expireIfDue(
                tenantId,
                secondBookingId
        )).thenReturn(Optional.empty());

        when(repository.expireIfDue(
                tenantId,
                thirdBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        int expired = useCase.execute(100);

        assertEquals(2, expired);

        verifyHistory(tenantId, firstBookingId);
        verifyHistory(tenantId, thirdBookingId);

        verify(historyUseCase, never()).executeWithActor(
                eq(tenantId),
                eq(secondBookingId),
                any(),
                any(),
                any(),
                any(),
                any()
        );

        verifyNoMoreInteractions(historyUseCase);
    }

    @Test
    void shouldPreserveTenantIdentityForEachCandidate() {

        UUID firstTenantId = UUID.randomUUID();
        UUID secondTenantId = UUID.randomUUID();

        UUID firstBookingId = UUID.randomUUID();
        UUID secondBookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                firstTenantId,
                                firstBookingId
                        ),
                        new ExpiredBookingCandidate(
                                secondTenantId,
                                secondBookingId
                        )
                ));

        when(repository.expireIfDue(
                firstTenantId,
                firstBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        when(repository.expireIfDue(
                secondTenantId,
                secondBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        int expired = useCase.execute(100);

        assertEquals(2, expired);

        verify(repository).expireIfDue(
                firstTenantId,
                firstBookingId
        );

        verify(repository).expireIfDue(
                secondTenantId,
                secondBookingId
        );

        verifyHistory(firstTenantId, firstBookingId);
        verifyHistory(secondTenantId, secondBookingId);

        verifyNoMoreInteractions(historyUseCase);
    }

    @Test
    void shouldRecordHistoryOnlyAfterSuccessfulUpdate() {

        UUID tenantId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                bookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        int expired = useCase.execute(100);

        assertEquals(1, expired);

        InOrder order = inOrder(
                repository,
                historyUseCase
        );

        order.verify(repository)
                .findDueForUpdate(100);

        order.verify(repository)
                .expireIfDue(tenantId, bookingId);

        order.verify(historyUseCase).executeWithActor(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(BookingStatus.EXPIRED),
                eq(BookingActor.system()),
                eq(EXPIRATION_REASON),
                eq(EXPIRED_AT)
        );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldPropagateRepositoryFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha ao consultar reservas expiradas."
                );

        when(repository.findDueForUpdate(100))
                .thenThrow(failure);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> useCase.execute(100)
                );

        assertSame(failure, exception);

        verify(repository, never()).expireIfDue(
                any(UUID.class),
                any(UUID.class)
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldPropagateHistoryFailureAndStopProcessing() {

        UUID tenantId = UUID.randomUUID();

        UUID firstBookingId = UUID.randomUUID();
        UUID secondBookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                firstBookingId
                        ),
                        new ExpiredBookingCandidate(
                                tenantId,
                                secondBookingId
                        )
                ));

        when(repository.expireIfDue(
                tenantId,
                firstBookingId
        )).thenReturn(Optional.of(EXPIRED_AT));

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha ao registrar histórico."
                );

        doThrow(failure)
                .when(historyUseCase)
                .executeWithActor(
                        eq(tenantId),
                        eq(firstBookingId),
                        eq(BookingStatus.PENDING_CONFIRMATION),
                        eq(BookingStatus.EXPIRED),
                        eq(BookingActor.system()),
                        eq(EXPIRATION_REASON),
                        eq(EXPIRED_AT)
                );

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> useCase.execute(100)
                );

        assertSame(failure, exception);

        verify(repository, never()).expireIfDue(
                tenantId,
                secondBookingId
        );

        verifyHistory(tenantId, firstBookingId);

        verifyNoMoreInteractions(historyUseCase);
    }

    private void verifyHistory(
            UUID tenantId,
            UUID bookingId
    ) {

        verify(historyUseCase).executeWithActor(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(BookingStatus.EXPIRED),
                eq(BookingActor.system()),
                eq(EXPIRATION_REASON),
                eq(EXPIRED_AT)
        );
    }
}
