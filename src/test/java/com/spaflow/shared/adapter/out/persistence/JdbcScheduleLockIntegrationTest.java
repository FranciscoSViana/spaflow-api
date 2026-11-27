package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcScheduleLockIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired
    private ScheduleLockPort scheduleLock;

    // =====================================================
    // CONTRATO TRANSACIONAL
    // =====================================================

    @Test
    void shouldRejectAcquisitionOutsideTransaction() {

        UUID tenantId = UUID.randomUUID();

        assertThatThrownBy(
                () -> scheduleLock.acquire(tenantId)
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    @Test
    void shouldRejectNullTenant() {

        assertThatThrownBy(() ->
                transactions.executeWithoutResult(
                        status -> scheduleLock.acquire(null)
                )
        ).isInstanceOf(NullPointerException.class)
                .hasMessageContaining("Tenant");
    }

    @Test
    void shouldRejectReadOnlyTransaction() {

        UUID tenantId = UUID.randomUUID();

        TransactionTemplate readOnlyTransaction =
                new TransactionTemplate(transactionManager);

        readOnlyTransaction.setReadOnly(true);

        assertThatThrownBy(() ->
                readOnlyTransaction.executeWithoutResult(status -> {

                    assertThat(
                            TransactionSynchronizationManager
                                    .isActualTransactionActive()
                    ).isTrue();

                    assertThat(
                            TransactionSynchronizationManager
                                    .isCurrentTransactionReadOnly()
                    ).isTrue();

                    scheduleLock.acquire(tenantId);
                })
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    // =====================================================
    // REENTRÂNCIA
    // =====================================================

    @Test
    void shouldAllowRepeatedAcquisitionInSameTransaction() {

        UUID tenantId = UUID.randomUUID();

        transactions.executeWithoutResult(status -> {

            configureTransactionTimeouts();

            scheduleLock.acquire(tenantId);

            scheduleLock.acquire(tenantId);

            scheduleLock.acquire(tenantId);

            assertThat(countCurrentAdvisoryLocks())
                    .isEqualTo(1);
        });
    }

    // =====================================================
    // LIBERAÇÃO APÓS COMMIT OU ROLLBACK
    // =====================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldReleaseLockAfterTransaction(
            boolean rollback
    ) {

        UUID tenantId = UUID.randomUUID();

        transactions.executeWithoutResult(status -> {

            configureTransactionTimeouts();

            scheduleLock.acquire(tenantId);

            assertThat(countCurrentAdvisoryLocks())
                    .isEqualTo(1);

            if (rollback) {
                status.setRollbackOnly();
            }
        });

        transactions.executeWithoutResult(status -> {

            assertThat(countCurrentAdvisoryLocks())
                    .isZero();

            configureTransactionTimeouts();

            scheduleLock.acquire(tenantId);

            assertThat(countCurrentAdvisoryLocks())
                    .isEqualTo(1);
        });
    }

    // =====================================================
    // CONCORRÊNCIA NO MESMO TENANT
    // =====================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldSerializeTransactionsForSameTenant(
            boolean rollbackFirstTransaction
    ) throws Exception {

        UUID tenantId = UUID.randomUUID();

        CountDownLatch firstAcquired =
                new CountDownLatch(1);

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CountDownLatch secondAcquired =
                new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<?> first = executor.submit(() ->

                    transactions.executeWithoutResult(status -> {

                        configureTransactionTimeouts();

                        scheduleLock.acquire(tenantId);

                        firstAcquired.countDown();

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseFirst,
                                TIMEOUT
                        );

                        if (rollbackFirstTransaction) {
                            status.setRollbackOnly();
                        }
                    })
            );

            try {

                PostgresConcurrencyTestSupport.awaitLatch(
                        firstAcquired,
                        TIMEOUT
                );

                int blockingPid =
                        findBlockingAdvisoryLockPid();

                Future<?> second = executor.submit(() ->

                        transactions.executeWithoutResult(
                                status -> {

                                    configureTransactionTimeouts();

                                    scheduleLock.acquire(tenantId);

                                    secondAcquired.countDown();
                                }
                        )
                );

                PostgresConcurrencyTestSupport
                        .awaitBlockedSessions(
                                jdbc,
                                blockingPid,
                                1,
                                Duration.ofSeconds(10)
                        );

                assertThat(secondAcquired.getCount())
                        .isEqualTo(1L);

                assertThat(second.isDone())
                        .isFalse();

                releaseFirst.countDown();

                first.get(30, TimeUnit.SECONDS);

                second.get(30, TimeUnit.SECONDS);

                assertThat(secondAcquired.getCount())
                        .isZero();

            } finally {

                releaseFirst.countDown();
            }
        }
    }

    // =====================================================
    // ISOLAMENTO ENTRE TENANTS
    // =====================================================

    @Test
    void shouldAllowConcurrentTransactionsForDifferentTenants()
            throws Exception {

        UUID firstTenant = UUID.randomUUID();
        UUID secondTenant = UUID.randomUUID();

        CountDownLatch firstAcquired =
                new CountDownLatch(1);

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<?> first = executor.submit(() ->

                    transactions.executeWithoutResult(status -> {

                        configureTransactionTimeouts();

                        scheduleLock.acquire(firstTenant);

                        firstAcquired.countDown();

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseFirst,
                                TIMEOUT
                        );
                    })
            );

            try {

                PostgresConcurrencyTestSupport.awaitLatch(
                        firstAcquired,
                        TIMEOUT
                );

                Future<?> second = executor.submit(() ->

                        transactions.executeWithoutResult(
                                status -> {

                                    configureTransactionTimeouts();

                                    scheduleLock.acquire(
                                            secondTenant
                                    );

                                    assertThat(
                                            countCurrentAdvisoryLocks()
                                    ).isEqualTo(1);
                                }
                        )
                );

                second.get(10, TimeUnit.SECONDS);

                assertThat(first.isDone())
                        .isFalse();

            } finally {

                releaseFirst.countDown();
            }

            first.get(30, TimeUnit.SECONDS);
        }
    }

    // =====================================================
    // SUPORTE POSTGRESQL
    // =====================================================

    private void configureTransactionTimeouts() {

        jdbc.execute(
                "SET LOCAL lock_timeout = '15s'"
        );

        jdbc.execute(
                "SET LOCAL statement_timeout = '20s'"
        );
    }

    private int countCurrentAdvisoryLocks() {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM pg_locks
                        WHERE locktype = 'advisory'
                          AND pid = pg_backend_pid()
                          AND granted = TRUE
                        """,
                Integer.class
        );

        return count == null ? 0 : count;
    }

    private int findBlockingAdvisoryLockPid() {

        Integer pid = jdbc.queryForObject(
                """
                        SELECT pid
                        FROM pg_locks
                        WHERE locktype = 'advisory'
                          AND granted = TRUE
                          AND database = (
                              SELECT oid
                              FROM pg_database
                              WHERE datname = current_database()
                          )
                        """,
                Integer.class
        );

        assertThat(pid).isNotNull();

        return pid;
    }
}
