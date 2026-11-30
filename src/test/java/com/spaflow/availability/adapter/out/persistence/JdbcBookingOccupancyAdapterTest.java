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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class JdbcBookingOccupancyAdapterTest {

    private JdbcTemplate jdbc;

    private JdbcBookingOccupancyAdapter adapter;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final Instant from = Instant.parse("2026-11-26T12:00:00Z");

    private final Instant to = Instant.parse("2026-11-26T20:00:00Z");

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
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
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
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldConsiderOnlyLogicallyActiveBookings() {

        adapter.findOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        sql.contains(
                                "status IN ('CONFIRMED', 'COMPLETED')"
                        )
                                && sql.contains(
                                "status = 'PENDING_CONFIRMATION'"
                        )
                                && sql.contains(
                                "expires_at > statement_timestamp()"
                        )
                ),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldUseHalfOpenIntervalOverlap() {

        adapter.findOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        sql.contains("occupied_start_at < ?")
                                && sql.contains(
                                "occupied_end_at > ?"
                        )
                ),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldRejectInvalidQueryInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.findOccupiedIntervals(
                        tenantId,
                        professionalId,
                        to,
                        from
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldConsiderPhysicalOccupancyWithoutExpirationFilter() {

        adapter.findPhysicalOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                null
        );

        verify(jdbc).query(
                argThat((String sql) -> {

                    String normalized = normalizeSql(sql);

                    return normalized.contains(
                            "status IN ( 'PENDING_CONFIRMATION', "
                                    + "'CONFIRMED', 'COMPLETED' )"
                    )
                            && !normalized.contains("expires_at")
                            && !normalized.contains(
                            "statement_timestamp()"
                    )
                            && !normalized.contains(
                            "clock_timestamp()"
                    )
                            && !normalized.contains("id <> ?");
                }),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldExcludeCurrentBookingFromPhysicalOccupancy() {

        UUID bookingId = UUID.randomUUID();

        adapter.findPhysicalOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                bookingId
        );

        verify(jdbc).query(
                argThat((String sql) -> {

                    String normalized = normalizeSql(sql);

                    return normalized.contains(
                            "status IN ( 'PENDING_CONFIRMATION', "
                                    + "'CONFIRMED', 'COMPLETED' )"
                    )
                            && normalized.contains("id <> ?")
                            && !normalized.contains("expires_at");
                }),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from)),
                eq(bookingId)
        );
    }

    @Test
    void shouldPreserveTenantAndProfessionalIsolationInPhysicalQuery() {

        adapter.findPhysicalOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                null
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        sql.contains("tenant_id = ?")
                                && sql.contains(
                                "professional_id = ?"
                        )
                ),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldUseHalfOpenIntervalForPhysicalOccupancy() {

        adapter.findPhysicalOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to,
                null
        );

        verify(jdbc).query(
                argThat((String sql) ->
                        sql.contains("occupied_start_at < ?")
                                && sql.contains(
                                "occupied_end_at > ?"
                        )
                ),
                ArgumentMatchers
                        .<RowMapper<OccupiedInterval>>any(),
                eq(tenantId),
                eq(professionalId),
                eq(Timestamp.from(to)),
                eq(Timestamp.from(from))
        );
    }

    @Test
    void shouldRejectInvalidPhysicalOccupancyInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        tenantId,
                        professionalId,
                        to,
                        from,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectEmptyPhysicalOccupancyInterval() {

        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        tenantId,
                        professionalId,
                        from,
                        from,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectNullTenantInPhysicalOccupancy() {

        assertThrows(
                NullPointerException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        null,
                        professionalId,
                        from,
                        to,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectNullProfessionalInPhysicalOccupancy() {

        assertThrows(
                NullPointerException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        tenantId,
                        null,
                        from,
                        to,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectNullStartInPhysicalOccupancy() {

        assertThrows(
                NullPointerException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        tenantId,
                        professionalId,
                        null,
                        to,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectNullEndInPhysicalOccupancy() {

        assertThrows(
                NullPointerException.class,
                () -> adapter.findPhysicalOccupiedIntervals(
                        tenantId,
                        professionalId,
                        from,
                        null,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    @Test
    void shouldRejectNullExcludedBookingInLogicalExclusionQuery() {

        assertThrows(
                NullPointerException.class,
                () -> adapter.findOccupiedIntervalsExcluding(
                        tenantId,
                        professionalId,
                        from,
                        to,
                        null
                )
        );

        verifyNoInteractions(jdbc);
    }

    private String normalizeSql(String sql) {

        return sql.replaceAll("\\s+", " ").trim();
    }
}
