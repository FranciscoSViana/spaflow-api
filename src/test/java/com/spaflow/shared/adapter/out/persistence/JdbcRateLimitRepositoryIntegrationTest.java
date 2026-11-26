package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import com.spaflow.shared.domain.ratelimit.RateLimitDecision;
import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;
import com.spaflow.support.TestSecurityProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest(properties = {
        "spaflow.security.rate-limit.cleanup.enabled=false",
        "spaflow.booking.expiration.enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcRateLimitRepositoryIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    private static final String SUBJECT = "a".repeat(64);

    private static final RateLimitPolicy POLICY =
            new RateLimitPolicy(
                    "TEST_POLICY",
                    3,
                    Duration.ofDays(1)
            );

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        TestSecurityProperties.register(registry);
    }

    @Autowired
    private RateLimitRepositoryPort repository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void clean() {

        jdbc.update(
                "DELETE FROM rate_limit_counters"
        );
    }

    // CT01
    @Test
    void shouldConsumeFirstRequest() {

        var result = repository.consume(
                POLICY,
                SUBJECT
        );

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(2);
        assertThat(requestCount()).isEqualTo(1);
    }

    // CT02
    @Test
    void shouldBlockRequestsAboveLimit() {

        for (int i = 0; i < 3; i++) {

            assertThat(
                    repository.consume(POLICY, SUBJECT)
                            .allowed()
            ).isTrue();
        }

        var denied = repository.consume(
                POLICY,
                SUBJECT
        );

        assertThat(denied.allowed()).isFalse();
        assertThat(denied.remaining()).isZero();

        assertThat(denied.retryAfter())
                .isPositive()
                .isLessThanOrEqualTo(POLICY.window());

        assertThat(requestCount()).isEqualTo(3);
    }

    // CT03
    @Test
    void shouldIsolateDifferentSubjects() {

        repository.consume(POLICY, SUBJECT);
        repository.consume(POLICY, SUBJECT);
        repository.consume(POLICY, SUBJECT);

        assertThat(
                repository.consume(POLICY, SUBJECT)
                        .allowed()
        ).isFalse();

        assertThat(
                repository.consume(
                        POLICY,
                        "b".repeat(64)
                ).allowed()
        ).isTrue();
    }

    // CT04
    @Test
    void shouldIsolateDifferentPolicies() {

        for (int i = 0; i < 3; i++) {
            repository.consume(POLICY, SUBJECT);
        }

        var anotherPolicy = new RateLimitPolicy(
                "ANOTHER_POLICY",
                3,
                Duration.ofDays(1)
        );

        assertThat(
                repository.consume(
                        anotherPolicy,
                        SUBJECT
                ).allowed()
        ).isTrue();
    }

    // CT05
    @Test
    void shouldAllowRequestsInNewWindow() {

        jdbc.update(
                """
                        INSERT INTO rate_limit_counters (
                            policy,
                            subject_hash,
                            window_start,
                            expires_at,
                            request_count
                        )
                        VALUES (
                            ?,
                            ?,
                            clock_timestamp() - INTERVAL '3 days',
                            clock_timestamp() - INTERVAL '2 days',
                            3
                        )
                        """,
                POLICY.name(),
                SUBJECT
        );

        var result = repository.consume(
                POLICY,
                SUBJECT
        );

        assertThat(result.allowed()).isTrue();
        assertThat(result.remaining()).isEqualTo(2);
    }

    // CT06
    @Test
    void shouldPreserveCounterAfterBusinessRollback() {

        var transaction =
                new TransactionTemplate(transactionManager);

        assertThatThrownBy(() ->
                transaction.executeWithoutResult(status -> {

                    repository.consume(
                            POLICY,
                            SUBJECT
                    );

                    throw new IllegalStateException(
                            "Business rollback"
                    );
                })
        ).isInstanceOf(IllegalStateException.class);

        assertThat(requestCount()).isEqualTo(1);
    }

    // CT07
    @Test
    void shouldDeleteOnlyExpiredCounters() {

        repository.consume(POLICY, SUBJECT);

        jdbc.update(
                """
                        INSERT INTO rate_limit_counters (
                            policy,
                            subject_hash,
                            window_start,
                            expires_at,
                            request_count
                        )
                        VALUES (
                            ?,
                            ?,
                            clock_timestamp() - INTERVAL '3 days',
                            clock_timestamp() - INTERVAL '2 days',
                            1
                        )
                        """,
                POLICY.name(),
                "b".repeat(64)
        );

        assertThat(repository.deleteExpired(100))
                .isEqualTo(1);

        assertThat(requestCount()).isEqualTo(1);

        assertThat(
                jdbc.queryForObject(
                        "SELECT COUNT(*) FROM rate_limit_counters",
                        Integer.class
                )
        ).isEqualTo(1);
    }

    // CT08
    @Test
    void shouldNotExceedLimitUnderConcurrentRequests()
            throws Exception {

        int totalRequests = 20;

        var policy = new RateLimitPolicy(
                "CONCURRENT_TEST",
                5,
                Duration.ofDays(1)
        );

        var executor = Executors.newFixedThreadPool(
                totalRequests
        );

        var ready = new CountDownLatch(totalRequests);
        var start = new CountDownLatch(1);

        List<Future<RateLimitDecision>> futures =
                new ArrayList<>();

        try {

            for (int i = 0; i < totalRequests; i++) {

                futures.add(
                        executor.submit(() -> {

                            ready.countDown();

                            if (!start.await(
                                    10,
                                    TimeUnit.SECONDS
                            )) {

                                throw new IllegalStateException(
                                        "Start timeout"
                                );
                            }

                            return repository.consume(
                                    policy,
                                    SUBJECT
                            );
                        })
                );
            }

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            int allowed = 0;
            int denied = 0;

            for (var future : futures) {

                var result = future.get(
                        30,
                        TimeUnit.SECONDS
                );

                if (result.allowed()) {
                    allowed++;
                } else {
                    denied++;
                }
            }

            assertThat(allowed).isEqualTo(5);
            assertThat(denied).isEqualTo(15);

            assertThat(
                    jdbc.queryForObject(
                            """
                                    SELECT request_count
                                    FROM rate_limit_counters
                                    WHERE policy = ?
                                      AND subject_hash = ?
                                    """,
                            Integer.class,
                            policy.name(),
                            SUBJECT
                    )
            ).isEqualTo(5);

        } finally {

            start.countDown();

            executor.shutdownNow();

            executor.awaitTermination(
                    10,
                    TimeUnit.SECONDS
            );
        }
    }

    private int requestCount() {

        return jdbc.queryForObject(
                """
                        SELECT COALESCE(SUM(request_count), 0)::INTEGER
                        FROM rate_limit_counters
                        WHERE policy = ?
                          AND subject_hash = ?
                        """,
                Integer.class,
                POLICY.name(),
                SUBJECT
        );
    }
}
