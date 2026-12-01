package com.spaflow.shared.adapter.out.persistence;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class JdbcDatabaseTimeAdapterTest {

    private static final String SQL =
            """
                    SELECT clock_timestamp()
                    """;

    private JdbcTemplate jdbc;

    private JdbcDatabaseTimeAdapter adapter;

    @BeforeEach
    void setUp() {

        jdbc = mock(JdbcTemplate.class);

        adapter = new JdbcDatabaseTimeAdapter(jdbc);
    }

    @Test
    void shouldReturnDatabaseTimeAsInstant() {

        OffsetDateTime databaseTime =
                OffsetDateTime.parse(
                        "2026-12-01T00:11:46.817-03:00"
                );

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenReturn(databaseTime);

        Instant result = adapter.now();

        assertThat(result).isEqualTo(
                Instant.parse(
                        "2026-12-01T03:11:46.817Z"
                )
        );

        verify(jdbc).queryForObject(
                SQL,
                OffsetDateTime.class
        );
    }

    @Test
    void shouldPreserveMicrosecondPrecision() {

        OffsetDateTime databaseTime =
                OffsetDateTime.parse(
                        "2026-12-01T03:11:46.123456Z"
                );

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenReturn(databaseTime);

        assertThat(adapter.now()).isEqualTo(
                Instant.parse(
                        "2026-12-01T03:11:46.123456Z"
                )
        );
    }

    @Test
    void shouldReturnSameInstantForDifferentOffsets() {

        OffsetDateTime saoPaulo =
                OffsetDateTime.parse(
                        "2026-12-01T00:00:00-03:00"
                );

        OffsetDateTime utc =
                OffsetDateTime.parse(
                        "2026-12-01T03:00:00Z"
                );

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenReturn(saoPaulo, utc);

        Instant first = adapter.now();

        Instant second = adapter.now();

        assertThat(first).isEqualTo(second);
    }

    @Test
    void shouldQueryDatabaseOnEveryInvocation() {

        OffsetDateTime first =
                OffsetDateTime.parse(
                        "2026-12-01T03:00:00Z"
                );

        OffsetDateTime second =
                first.plusSeconds(3);

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenReturn(first, second);

        assertThat(adapter.now())
                .isEqualTo(first.toInstant());

        assertThat(adapter.now())
                .isEqualTo(second.toInstant());

        verify(jdbc, times(2)).queryForObject(
                SQL,
                OffsetDateTime.class
        );
    }

    @Test
    void shouldRejectNullDatabaseTime() {

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenReturn(null);

        assertThatThrownBy(adapter::now)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(
                        "referência temporal"
                );
    }

    @Test
    void shouldPropagateDatabaseFailureWithoutFallback() {

        DataAccessResourceFailureException failure =
                new DataAccessResourceFailureException(
                        "Banco indisponível."
                );

        when(jdbc.queryForObject(
                SQL,
                OffsetDateTime.class
        )).thenThrow(failure);

        assertThatThrownBy(adapter::now)
                .isSameAs(failure);
    }

    @Test
    void shouldRejectNullJdbcTemplate() {

        assertThatThrownBy(() ->
                new JdbcDatabaseTimeAdapter(null)
        ).isInstanceOf(NullPointerException.class);
    }
}
