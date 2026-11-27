package com.spaflow.booking.support;

import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

public final class OrderedScheduleConcurrencyTestSupport {

    private OrderedScheduleConcurrencyTestSupport() {
    }

    public static <A, B> ConcurrentResult<A, B> execute(
            UUID tenantId,
            ScheduleLockPort scheduleLock,
            PlatformTransactionManager transactionManager,
            JdbcTemplate jdbc,
            Supplier<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<A> first = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(60);

                    return transaction.execute(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        scheduleLock.acquire(tenantId);

                        A result = firstOperation.get();

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseFirst,
                                Duration.ofSeconds(30)
                        );

                        return result;
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(exception);

                    throw exception;
                }
            });

            Future<B> second;

            try {

                int pid = blockerPid.get(
                        15,
                        TimeUnit.SECONDS
                );

                second = executor.submit(secondOperation);

                // Comprovar que a segunda operação
                // está efetivamente bloqueada.
                PostgresConcurrencyTestSupport.awaitBlockedSessions(
                        jdbc,
                        pid,
                        1,
                        Duration.ofSeconds(15)
                );

            } finally {

                // Permitir o COMMIT da primeira transação.
                releaseFirst.countDown();
            }

            A firstResult = first.get(
                    20,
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

            releaseFirst.countDown();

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
