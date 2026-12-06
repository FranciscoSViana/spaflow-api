package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityAuditOutboxWorkerTest {

    private final SecurityAuditOutboxRepositoryPort repository =
            mock(SecurityAuditOutboxRepositoryPort.class);

    private final PlatformTransactionManager transactionManager =
            mock(PlatformTransactionManager.class);

    private final TransactionStatus transactionStatus =
            mock(TransactionStatus.class);

    private final SecurityAuditOutboxPolicy policy =
            new SecurityAuditOutboxPolicy(
                    3,
                    10,
                    Duration.ofSeconds(5),
                    Duration.ofMinutes(15)
            );

    private SecurityAuditOutboxWorker worker;

    @BeforeEach
    void setUp() {

        when(
                transactionManager.getTransaction(
                        any(TransactionDefinition.class)
                )
        ).thenReturn(transactionStatus);

        worker = new SecurityAuditOutboxWorker(
                repository,
                policy,
                transactionManager
        );
    }

    @Test
    void shouldReturnZeroWhenOutboxIsEmpty() {

        when(repository.processNext(policy))
                .thenReturn(false);

        assertEquals(0, worker.process());

        verify(repository).processNext(policy);

        verify(transactionManager)
                .commit(transactionStatus);
    }

    @Test
    void shouldStopWhenNoMoreEventsAreAvailable() {

        when(repository.processNext(policy))
                .thenReturn(true, true, false);

        assertEquals(2, worker.process());

        verify(repository, times(3))
                .processNext(policy);

        verify(transactionManager, times(3))
                .commit(transactionStatus);
    }

    @Test
    void shouldRespectConfiguredBatchSize() {

        when(repository.processNext(policy))
                .thenReturn(true);

        assertEquals(3, worker.process());

        verify(repository, times(3))
                .processNext(policy);

        verify(transactionManager, times(3))
                .commit(transactionStatus);
    }

    @Test
    void shouldUseIndependentTransactionForEachEvent() {

        when(repository.processNext(policy))
                .thenReturn(true);

        worker.process();

        ArgumentCaptor<TransactionDefinition> captor =
                ArgumentCaptor.forClass(
                        TransactionDefinition.class
                );

        verify(transactionManager, times(3))
                .getTransaction(captor.capture());

        for (TransactionDefinition definition :
                captor.getAllValues()) {

            assertEquals(
                    TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                    definition.getPropagationBehavior()
            );

            assertEquals(
                    15,
                    definition.getTimeout()
            );
        }
    }

    @Test
    void shouldRollbackWhenProcessingThrowsException() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated processing failure"
                );

        when(repository.processNext(policy))
                .thenThrow(failure);

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        worker::process
                )
        );

        verify(transactionManager)
                .rollback(transactionStatus);

        verify(transactionManager, never())
                .commit(any());

        verify(repository).processNext(policy);
    }

    @Test
    void shouldPreservePreviousCommitWhenNextEventFails() {

        when(repository.processNext(policy))
                .thenReturn(true)
                .thenThrow(
                        new IllegalStateException(
                                "Simulated second event failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                worker::process
        );

        verify(transactionManager)
                .commit(transactionStatus);

        verify(transactionManager)
                .rollback(transactionStatus);

        verify(repository, times(2))
                .processNext(policy);
    }
}
