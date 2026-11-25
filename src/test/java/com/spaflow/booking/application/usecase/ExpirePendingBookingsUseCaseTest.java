package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.BookingStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpirePendingBookingsUseCaseTest {

    private static final Instant NOW =
            Instant.parse("2026-11-22T12:00:00Z");

    @Mock
    private BookingExpirationRepositoryPort repository;

    @Mock
    private RecordBookingStatusHistoryUseCase historyUseCase;

    private ExpirePendingBookingsUseCase useCase;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

        useCase = new ExpirePendingBookingsUseCase(
                repository,
                historyUseCase,
                clock
        );
    }

    @Test
    void shouldExpirePendingBookingAndRecordHistory() {
        UUID tenantId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(NOW, 100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                bookingId
                        )
                ));

        when(repository.expireIfDue(tenantId, bookingId, NOW))
                .thenReturn(true);

        int expired = useCase.execute(100);

        assertEquals(1, expired);

        verify(historyUseCase).execute(
                eq(tenantId),
                eq(bookingId),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(BookingStatus.EXPIRED),
                isNull(),
                eq("Prazo de confirmação expirado automaticamente.")
        );
    }

    @Test
    void shouldNotRecordHistoryWhenUpdateFails() {
        UUID tenantId = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID();

        when(repository.findDueForUpdate(NOW, 100))
                .thenReturn(List.of(
                        new ExpiredBookingCandidate(
                                tenantId,
                                bookingId
                        )
                ));

        when(repository.expireIfDue(tenantId, bookingId, NOW))
                .thenReturn(false);

        int expired = useCase.execute(100);

        assertEquals(0, expired);
        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldReturnZeroWhenThereAreNoExpiredBookings() {
        when(repository.findDueForUpdate(NOW, 100))
                .thenReturn(List.of());

        int expired = useCase.execute(100);

        assertEquals(0, expired);

        verify(repository, never()).expireIfDue(
                any(), any(), any()
        );

        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldRejectInvalidBatchSize() {
        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(0)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(501)
        );

        verifyNoInteractions(repository, historyUseCase);
    }
}
