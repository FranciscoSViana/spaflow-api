package com.spaflow.shared.adapter.out.persistence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
class JdbcDatabaseTimeAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    "postgres:17-alpine"
            );

    private JdbcTemplate jdbc;

    private JdbcDatabaseTimeAdapter adapter;

    private TransactionTemplate transactions;

    @BeforeEach
    void setUp() {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setDriverClassName(
                "org.postgresql.Driver"
        );

        dataSource.setUrl(
                POSTGRES.getJdbcUrl()
        );

        dataSource.setUsername(
                POSTGRES.getUsername()
        );

        dataSource.setPassword(
                POSTGRES.getPassword()
        );

        jdbc = new JdbcTemplate(dataSource);

        adapter = new JdbcDatabaseTimeAdapter(jdbc);

        transactions = new TransactionTemplate(
                new DataSourceTransactionManager(
                        dataSource
                )
        );
    }

    @Test
    void shouldReturnActualPostgresTime() {

        Instant before = queryDatabaseTime();

        Instant result = adapter.now();

        Instant after = queryDatabaseTime();

        assertThat(result)
                .isBetween(before, after);
    }

    @Test
    void shouldNotFreezeTimeAtTransactionStart() {

        transactions.executeWithoutResult(status -> {

            Instant transactionStart =
                    queryTransactionTime();

            Instant first = adapter.now();

            jdbc.execute(
                    "SELECT pg_sleep(0.2)"
            );

            Instant second = adapter.now();

            Instant transactionTimeAfterSleep =
                    queryTransactionTime();

            assertThat(transactionTimeAfterSleep)
                    .isEqualTo(transactionStart);

            assertThat(second)
                    .isAfter(first);

            assertThat(
                    Duration.between(first, second)
            ).isGreaterThanOrEqualTo(
                    Duration.ofMillis(150)
            );
        });
    }

    @Test
    void shouldReturnTimeIndependentlyOfSessionTimezone() {

        transactions.executeWithoutResult(status -> {

            jdbc.execute(
                    "SET LOCAL TIME ZONE 'UTC'"
            );

            Instant first = adapter.now();

            jdbc.execute(
                    """
                            SET LOCAL TIME ZONE
                                'America/Sao_Paulo'
                            """
            );

            Instant second = adapter.now();

            jdbc.execute(
                    """
                            SET LOCAL TIME ZONE
                                'Asia/Kathmandu'
                            """
            );

            Instant third = adapter.now();

            assertThat(second)
                    .isAfterOrEqualTo(first);

            assertThat(third)
                    .isAfterOrEqualTo(second);

            assertThat(third)
                    .isBeforeOrEqualTo(
                            queryDatabaseTime()
                    );
        });
    }

    @Test
    void shouldSupportReadOnlyTransaction() {

        TransactionTemplate readOnly =
                new TransactionTemplate(
                        Objects.requireNonNull(
                                transactions
                                        .getTransactionManager()
                        )
                );

        readOnly.setReadOnly(true);

        Instant result = readOnly.execute(
                status -> adapter.now()
        );

        assertThat(result).isNotNull();
    }

    private Instant queryDatabaseTime() {

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        "SELECT clock_timestamp()",
                        OffsetDateTime.class
                )
        ).toInstant();
    }

    private Instant queryTransactionTime() {

        return Objects.requireNonNull(
                jdbc.queryForObject(
                        "SELECT transaction_timestamp()",
                        OffsetDateTime.class
                )
        ).toInstant();
    }
}
