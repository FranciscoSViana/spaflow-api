package com.spaflow.shared.adapter.in.scheduler;

import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RateLimitCleanupSchedulerTest {

    @Mock
    private RateLimitRepositoryPort repository;

    private RateLimitCleanupScheduler scheduler;

    @BeforeEach
    void setUp() {

        scheduler = new RateLimitCleanupScheduler(repository);
    }

    @Test
    void shouldStopWhenNoExpiredCountersExist() {

        when(repository.deleteExpired(1000))
                .thenReturn(0);

        scheduler.execute();

        verify(repository).deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldStopAfterPartialBatch() {

        when(repository.deleteExpired(1000))
                .thenReturn(350);

        scheduler.execute();

        verify(repository).deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldContinueAfterFullBatch() {

        when(repository.deleteExpired(1000))
                .thenReturn(1000, 250);

        scheduler.execute();

        verify(repository, times(2))
                .deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldContinueUntilEmptyBatch() {

        when(repository.deleteExpired(1000))
                .thenReturn(1000, 1000, 0);

        scheduler.execute();

        verify(repository, times(3))
                .deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldNeverExceedMaximumNumberOfBatches() {

        when(repository.deleteExpired(1000))
                .thenReturn(1000);

        scheduler.execute();

        verify(repository, times(10))
                .deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldHandleRepositoryFailure() {

        when(repository.deleteExpired(1000))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                );

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        verify(repository).deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldStopCurrentExecutionWhenBatchFails() {

        when(repository.deleteExpired(1000))
                .thenReturn(1000)
                .thenThrow(
                        new IllegalStateException(
                                "Simulated batch failure"
                        )
                );

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        verify(repository, times(2))
                .deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldRecoverOnNextExecutionAfterFailure() {

        when(repository.deleteExpired(1000))
                .thenThrow(
                        new IllegalStateException(
                                "Simulated database failure"
                        )
                )
                .thenReturn(25);

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        assertThatCode(scheduler::execute)
                .doesNotThrowAnyException();

        verify(repository, times(2))
                .deleteExpired(1000);

        verifyNoMoreInteractions(repository);
    }
}
