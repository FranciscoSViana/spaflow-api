package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import com.spaflow.shared.domain.ratelimit.RateLimitDecision;
import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Objects;

@Repository
public class JdbcRateLimitRepository
        implements RateLimitRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcRateLimitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RateLimitDecision consume(
            RateLimitPolicy policy,
            String subjectHash
    ) {

        Objects.requireNonNull(policy);

        if (subjectHash == null
                || !subjectHash.matches("[a-f0-9]{64}")) {

            throw new IllegalArgumentException(
                    "Identificador de rate limiting inválido."
            );
        }

        long windowSeconds = policy.window().toSeconds();

        RateLimitDecision decision = jdbc.queryForObject(
                """
                        WITH current_window AS MATERIALIZED (
                            SELECT
                                date_bin(
                                    CAST(? AS BIGINT) * INTERVAL '1 second',
                                    statement_timestamp(),
                                    TIMESTAMPTZ '1970-01-01 00:00:00+00'
                                ) AS window_start
                        ),
                        consumed AS (
                            INSERT INTO rate_limit_counters (
                                policy,
                                subject_hash,
                                window_start,
                                expires_at,
                                request_count
                            )
                            SELECT
                                ?,
                                ?,
                                window_start,
                                window_start
                                    + CAST(? AS BIGINT) * INTERVAL '1 second',
                                1
                            FROM current_window
                            ON CONFLICT (
                                policy,
                                subject_hash,
                                window_start
                            )
                            DO UPDATE SET
                                request_count =
                                    rate_limit_counters.request_count + 1
                            WHERE rate_limit_counters.request_count < ?
                            RETURNING request_count
                        )
                        SELECT
                            EXISTS (
                                SELECT 1 FROM consumed
                            ) AS allowed,
                            COALESCE(
                                (SELECT request_count FROM consumed),
                                0
                            ) AS request_count,
                            GREATEST(
                                1,
                                CEIL(
                                    EXTRACT(
                                        EPOCH FROM (
                                            window_start
                                            + CAST(? AS BIGINT)
                                                * INTERVAL '1 second'
                                            - clock_timestamp()
                                        )
                                    )
                                )
                            )::BIGINT AS retry_after
                        FROM current_window
                        """,
                (rs, rowNum) -> {

                    if (rs.getBoolean("allowed")) {

                        int remaining =
                                policy.limit()
                                        - rs.getInt("request_count");

                        return RateLimitDecision.allowed(
                                Math.max(0, remaining)
                        );
                    }

                    return RateLimitDecision.denied(
                            Duration.ofSeconds(
                                    rs.getLong("retry_after")
                            )
                    );
                },
                windowSeconds,
                policy.name(),
                subjectHash,
                windowSeconds,
                policy.limit(),
                windowSeconds
        );

        return Objects.requireNonNull(decision);
    }

    @Override
    @Transactional
    public int deleteExpired(int batchSize) {

        if (batchSize < 1 || batchSize > 10_000) {
            throw new IllegalArgumentException(
                    "Tamanho do lote inválido."
            );
        }

        return jdbc.update(
                """
                        WITH expired AS (
                            SELECT
                                policy,
                                subject_hash,
                                window_start
                            FROM rate_limit_counters
                            WHERE expires_at <= clock_timestamp()
                            ORDER BY expires_at
                            LIMIT ?
                            FOR UPDATE SKIP LOCKED
                        )
                        DELETE FROM rate_limit_counters c
                        USING expired e
                        WHERE c.policy = e.policy
                          AND c.subject_hash = e.subject_hash
                          AND c.window_start = e.window_start
                        """,
                batchSize
        );
    }
}
