package com.spaflow.booking.adapter.in.scheduler;

import com.spaflow.booking.application.usecase.ExpirePendingBookingsUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingExpirationSchedulerTest {

    @Mock
    private ExpirePendingBookingsUseCase useCase;

    private BookingExpirationScheduler scheduler;

    @BeforeEach
    void setUp() {

        scheduler = new BookingExpirationScheduler(useCase);
    }

    @Test
    void shouldExpireBookingsUsingExpectedBatchSize() {

        when(useCase.execute(100))
                .thenReturn(15);

        scheduler.expirePendingBookings();

        verify(useCase).execute(100);

        verifyNoMoreInteractions(useCase);
    }

    @Test
    void shouldCompleteWhenNoBookingsAreExpired() {

        when(useCase.execute(100))
                .thenReturn(0);

        assertThatCode(scheduler::expirePendingBookings)
                .doesNotThrowAnyException();

        verify(useCase).execute(100);

        verifyNoMoreInteractions(useCase);
    }

    @Test
    void shouldProcessOnlyOneBatchPerExecution() {

        when(useCase.execute(100))
                .thenReturn(100);

        scheduler.expirePendingBookings();

        verify(useCase, times(1))
                .execute(100);

        verifyNoMoreInteractions(useCase);
    }

    @Test
    void shouldPropagateUseCaseFailure() {

        var failure = new IllegalStateException(
                "Simulated database failure"
        );

        when(useCase.execute(100))
                .thenThrow(failure);

        assertThatThrownBy(
                scheduler::expirePendingBookings
        ).isSameAs(failure);

        verify(useCase).execute(100);
    }

    @Test
    void shouldAllowSubsequentExecutionAfterFailure() {

        when(useCase.execute(100))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                )
                .thenReturn(5);

        assertThatThrownBy(
                scheduler::expirePendingBookings
        ).isInstanceOf(IllegalStateException.class);

        assertThatCode(scheduler::expirePendingBookings)
                .doesNotThrowAnyException();

        verify(useCase, times(2))
                .execute(100);
    }
}
