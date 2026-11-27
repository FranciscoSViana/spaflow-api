package com.spaflow.booking.support;

import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;

public final class ScheduleConcurrencyTestSupport {

    private ScheduleConcurrencyTestSupport() {
    }

    public static <A, B> ConcurrentResult<A, B> executeCompetingOperations(
            UUID tenantId,
            ScheduleLockPort scheduleLock,
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbc,
            Callable<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        CountDownLatch releaseLock = new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(3);

        try {

            Future<?> blocker = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(60);

                    transaction.executeWithoutResult(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        scheduleLock.acquire(tenantId);

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseLock,
                                Duration.ofSeconds(45)
                        );
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(exception);

                    throw exception;
                }
            });

            Future<A> first;
            Future<B> second;

            try {

                int pid = blockerPid.get(
                        15,
                        TimeUnit.SECONDS
                );

                first = executor.submit(firstOperation);

                second = executor.submit(secondOperation);

                PostgresConcurrencyTestSupport.awaitBlockedSessions(
                        jdbc,
                        pid,
                        2,
                        Duration.ofSeconds(15)
                );

                int blockedSessions =
                        PostgresConcurrencyTestSupport
                                .blockedSessionCount(jdbc, pid);

                if (blockedSessions != 2) {
                    throw new AssertionError(
                            "Esperadas duas sessões bloqueadas, "
                                    + "mas foram encontradas: "
                                    + blockedSessions
                    );
                }

            } finally {
                releaseLock.countDown();
            }

            blocker.get(20, TimeUnit.SECONDS);

            A firstResult = first.get(
                    30,
                    TimeUnit.SECONDS
            );

            B secondResult = second.get(
                    30,
                    TimeUnit.SECONDS
            );

            return new ConcurrentResult<>(
                    firstResult,
                    secondResult
            );

        } finally {

            releaseLock.countDown();

            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {
                throw new IllegalStateException(
                        "As tarefas concorrentes não terminaram."
                );
            }
        }
    }

    public record ConcurrentResult<A, B>(
            A first,
            B second
    ) {
    }
}
