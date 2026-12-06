package com.spaflow.identity.adapter.in.scheduler;

import com.spaflow.identity.application.usecase.SecurityAuditOutboxWorker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityAuditOutboxSchedulerTest {

    private final SecurityAuditOutboxWorker worker =
            mock(SecurityAuditOutboxWorker.class);

    private final SecurityAuditOutboxScheduler scheduler =
            new SecurityAuditOutboxScheduler(worker);

    @Test
    void shouldExecuteWorker() {

        when(worker.process())
                .thenReturn(5);

        assertDoesNotThrow(
                scheduler::execute
        );

        verify(worker).process();
    }

    @Test
    void shouldHandleEmptyOutbox() {

        when(worker.process())
                .thenReturn(0);

        assertDoesNotThrow(
                scheduler::execute
        );

        verify(worker).process();
    }

    @Test
    void shouldNotPropagateWorkerFailure() {

        when(worker.process())
                .thenThrow(
                        new IllegalStateException(
                                "Simulated worker failure"
                        )
                );

        assertDoesNotThrow(
                scheduler::execute
        );

        verify(worker).process();
    }

    @Test
    void shouldAllowNextExecutionAfterFailure() {

        when(worker.process())
                .thenThrow(
                        new IllegalStateException(
                                "Simulated first execution failure"
                        )
                )
                .thenReturn(1);

        assertDoesNotThrow(
                scheduler::execute
        );

        assertDoesNotThrow(
                scheduler::execute
        );

        verify(worker, times(2))
                .process();
    }
}
