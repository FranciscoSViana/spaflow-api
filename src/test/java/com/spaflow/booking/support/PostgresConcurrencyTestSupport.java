package com.spaflow.booking.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public final class PostgresConcurrencyTestSupport {

    private PostgresConcurrencyTestSupport() {
    }

    public static int currentBackendPid(
            JdbcTemplate jdbc
    ) {
        return Objects.requireNonNull(
                jdbc.queryForObject(
                        "SELECT pg_backend_pid()",
                        Integer.class
                )
        );
    }

    // =====================================================
    // BLOQUEIOS DIRETOS E TRANSITIVOS
    // =====================================================

    public static int blockedSessionCount(
            JdbcTemplate jdbc,
            int blockingPid
    ) {

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        """
                                WITH RECURSIVE lock_edges AS MATERIALIZED (
                                    SELECT
                                        a.pid AS blocked_pid,
                                        b.blocking_pid
                                    FROM pg_stat_activity a
                                    CROSS JOIN LATERAL
                                        unnest(pg_blocking_pids(a.pid))
                                        AS b(blocking_pid)
                                    WHERE a.datname = current_database()
                                ),
                                blocked_sessions(pid) AS (
                                    SELECT CAST(? AS integer)
                                
                                    UNION
                                
                                    SELECT e.blocked_pid
                                    FROM lock_edges e
                                    JOIN blocked_sessions s
                                      ON e.blocking_pid = s.pid
                                )
                                SELECT COUNT(*)::integer - 1
                                FROM blocked_sessions
                                """,
                        Integer.class,
                        blockingPid
                )
        );
    }

    // =====================================================
    // AGUARDAR CONTENÇÃO REAL
    // =====================================================

    public static void awaitBlockedSessions(
            JdbcTemplate jdbc,
            int blockingPid,
            int minimumSessions,
            Duration timeout
    ) throws InterruptedException {

        Objects.requireNonNull(jdbc);
        Objects.requireNonNull(timeout);

        if (blockingPid <= 0) {
            throw new IllegalArgumentException(
                    "PID bloqueador inválido."
            );
        }

        if (minimumSessions <= 0) {
            throw new IllegalArgumentException(
                    "Quantidade de sessões inválida."
            );
        }

        if (timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException(
                    "Timeout deve ser positivo."
            );
        }

        long startedAt = System.nanoTime();

        int lastObservedCount = 0;

        while (
                System.nanoTime() - startedAt
                        < timeout.toNanos()
        ) {

            lastObservedCount = blockedSessionCount(
                    jdbc,
                    blockingPid
            );

            if (lastObservedCount >= minimumSessions) {
                return;
            }

            TimeUnit.MILLISECONDS.sleep(25);
        }

        throw new AssertionError(
                """
                        Não foram observadas as sessões bloqueadas.
                        
                        PID bloqueador: %d
                        Sessões esperadas: %d
                        Sessões observadas: %d
                        Timeout: %s
                        
                        Diagnóstico PostgreSQL:
                        %s
                        """.formatted(
                        blockingPid,
                        minimumSessions,
                        lastObservedCount,
                        timeout,
                        describeSessions(jdbc)
                )
        );
    }

    // =====================================================
    // DIAGNÓSTICO DAS SESSÕES
    // =====================================================

    public static String describeSessions(
            JdbcTemplate jdbc
    ) {

        List<Map<String, Object>> sessions =
                jdbc.queryForList(
                        """
                                SELECT
                                    pid,
                                    state,
                                    wait_event_type,
                                    wait_event,
                                    pg_blocking_pids(pid)::text
                                        AS blocking_pids,
                                    xact_start
                                FROM pg_stat_activity
                                WHERE datname = current_database()
                                  AND pid <> pg_backend_pid()
                                ORDER BY pid
                                """
                );

        StringBuilder result = new StringBuilder();

        for (Map<String, Object> session : sessions) {

            result.append(session)
                    .append(System.lineSeparator());
        }

        return result.toString();
    }

    // =====================================================
    // SINCRONIZAÇÃO ENTRE THREADS
    // =====================================================

    public static void awaitLatch(
            CountDownLatch latch,
            Duration timeout
    ) {

        try {

            boolean released = latch.await(
                    timeout.toMillis(),
                    TimeUnit.MILLISECONDS
            );

            if (!released) {
                throw new AssertionError(
                        "Timeout aguardando sincronização."
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Thread de teste interrompida.",
                    exception
            );
        }
    }
}
