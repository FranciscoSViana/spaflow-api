package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.domain.model.OccupiedInterval;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class JdbcBookingOccupancyAdapterTest {

    private JdbcTemplate jdbc;
    private JdbcBookingOccupancyAdapter adapter;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();

    private final Instant from =
            Instant.parse("2026-11-26T12:00:00Z");

    private final Instant to =
            Instant.parse("2026-11-26T20:00:00Z");

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        adapter = new JdbcBookingOccupancyAdapter(jdbc);
    }

    @Test
    void shouldExcludeCurrentBooking() {
        UUID bookingId = UUID.randomUUID();

        adapter.findOccupiedIntervalsExcluding(
                tenantId,
                professionalId,
                from,
                to,
                bookingId
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        sql.contains("id <> ?")),
                any(org.springframework.jdbc.core.RowMapper.class),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from)),
                eq(bookingId)
        );
    }

    @Test
    void shouldKeepNormalOccupancyQuery() {
        adapter.findOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        !sql.contains("id <> ?")),
                ArgumentMatchers.<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }
}
