package com.spaflow.dashboard.application.service;

import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.OccupancyDashboardQueryPort;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.OccupancyFilter;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy.InstantInterval;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OccupancyDashboardApplicationServiceTest {

    private static final UUID TENANT =
            UUID.randomUUID();

    private static final UUID PROFESSIONAL =
            UUID.randomUUID();

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final LocalDate TODAY =
            LocalDate.of(2026, 12, 9);

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    @Mock
    private DashboardTenantQueryPort tenants;

    @Mock
    private OccupancyDashboardQueryPort queries;

    @Mock
    private DatabaseTimePort databaseTime;

    private OccupancyDashboardApplicationService service;

    @BeforeEach
    void setUp() {

        service =
                new OccupancyDashboardApplicationService(

                        tenants,

                        queries,

                        databaseTime
                );
    }

    @Test
    void shouldCalculateWorkingWindowIntersection() {

        configure(

                new OccupancyDashboardQueryPort.Snapshot(

                        List.of(PROFESSIONAL),

                        List.of(
                                hours(null, 9, 18),
                                hours(PROFESSIONAL, 10, 17)
                        ),

                        List.of(),

                        List.of()
                )
        );

        var result =
                service.summarize(
                        TENANT,
                        filter(TODAY, TODAY, null)
                );

        assertEquals(
                minutes(420),
                result.totals().grossCapacityMillis()
        );
    }

    @Test
    void shouldCombineGlobalAndIndividualBlocks() {

        configure(

                new OccupancyDashboardQueryPort.Snapshot(

                        List.of(PROFESSIONAL),

                        List.of(
                                hours(null, 9, 18),
                                hours(PROFESSIONAL, 9, 17)
                        ),

                        List.of(

                                new OccupancyDashboardQueryPort
                                        .ScopedInterval(
                                        null,
                                        interval(10, 12)
                                ),

                                new OccupancyDashboardQueryPort
                                        .ScopedInterval(
                                        PROFESSIONAL,
                                        interval(11, 13)
                                )
                        ),

                        List.of()
                )
        );

        var result =
                service.summarize(
                        TENANT,
                        filter(TODAY, TODAY, null)
                );

        assertEquals(
                minutes(480),
                result.totals().grossCapacityMillis()
        );

        assertEquals(
                minutes(180),
                result.totals().blockedMillis()
        );

        assertEquals(
                minutes(300),
                result.totals().netCapacityMillis()
        );
    }

    @Test
    void shouldCalculateReservedAndCompletedCapacity() {

        configure(

                new OccupancyDashboardQueryPort.Snapshot(

                        List.of(PROFESSIONAL),

                        List.of(
                                hours(null, 9, 17),
                                hours(PROFESSIONAL, 9, 17)
                        ),

                        List.of(

                                new OccupancyDashboardQueryPort
                                        .ScopedInterval(
                                        null,
                                        interval(12, 13)
                                )
                        ),

                        List.of(

                                new OccupancyDashboardQueryPort
                                        .BookingInterval(
                                        PROFESSIONAL,
                                        interval(9, 10),
                                        true
                                ),

                                new OccupancyDashboardQueryPort
                                        .BookingInterval(
                                        PROFESSIONAL,
                                        interval(13, 15),
                                        false
                                )
                        )
                )
        );

        var result =
                service.summarize(
                        TENANT,
                        filter(TODAY, TODAY, null)
                );

        assertEquals(
                minutes(420),
                result.totals().netCapacityMillis()
        );

        assertEquals(
                minutes(60),
                result.totals().completedMillis()
        );

        assertEquals(
                minutes(120),
                result.totals().reservedMillis()
        );

        assertEquals(
                minutes(240),
                result.totals().freeMillis()
        );

        assertEquals(

                new BigDecimal("42.86"),

                result.totals().occupancyRate()
        );
    }

    @Test
    void shouldReturnZeroCapacityWithoutProfessionalHours() {

        configure(

                new OccupancyDashboardQueryPort.Snapshot(

                        List.of(PROFESSIONAL),

                        List.of(
                                hours(null, 9, 18)
                        ),

                        List.of(),

                        List.of()
                )
        );

        var result =
                service.summarize(
                        TENANT,
                        filter(TODAY, TODAY, null)
                );

        assertEquals(
                0,
                result.totals().grossCapacityMillis()
        );

        assertNull(
                result.totals().occupancyRate()
        );
    }

    @Test
    void shouldReturnEmptyWithoutProfessionals() {

        configure(emptySnapshot());

        var result =
                service.summarize(
                        TENANT,
                        filter(TODAY, TODAY, null)
                );

        assertTrue(
                result.professionals().isEmpty()
        );

        assertNull(
                result.totals().occupancyRate()
        );
    }

    @Test
    void shouldForwardTenantPeriodAndProfessional() {

        configure(emptySnapshot());

        service.summarize(

                TENANT,

                filter(
                        TODAY,
                        TODAY.plusDays(1),
                        PROFESSIONAL
                )
        );

        var captor =
                ArgumentCaptor.forClass(
                        OccupancyDashboardQueryPort.Query.class
                );

        verify(queries).load(
                captor.capture()
        );

        var query = captor.getValue();

        assertEquals(
                TENANT,
                query.tenantId()
        );

        assertEquals(
                PROFESSIONAL,
                query.professionalId()
        );

        assertEquals(

                Instant.parse("2026-12-09T03:00:00Z"),

                query.fromInclusive()
        );

        assertEquals(

                Instant.parse("2026-12-11T03:00:00Z"),

                query.toExclusive()
        );

        assertEquals(
                NOW,
                query.referenceTime()
        );

        verify(databaseTime).now();
    }

    @Test
    void shouldRejectPastPeriod() {

        configureTenant();

        assertThrows(

                IllegalArgumentException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                TODAY.minusDays(1),
                                TODAY,
                                null
                        )
                )
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldRejectPeriodAboveProjectionHorizon() {

        configureTenant();

        assertThrows(

                IllegalArgumentException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                TODAY,
                                TODAY.plusDays(91),
                                null
                        )
                )
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldAcceptMaximumProjectionHorizon() {

        configure(emptySnapshot());

        assertDoesNotThrow(

                () -> service.summarize(

                        TENANT,

                        filter(
                                TODAY,
                                TODAY.plusDays(90),
                                null
                        )
                )
        );
    }

    @Test
    void shouldRejectUnavailableTenant() {

        when(
                tenants.findTimezone(TENANT)
        ).thenReturn(
                Optional.empty()
        );

        assertThrows(

                DashboardTenantUnavailableException.class,

                () -> service.summarize(

                        TENANT,

                        filter(TODAY, TODAY, null)
                )
        );

        verifyNoInteractions(
                databaseTime,
                queries
        );
    }

    @Test
    void shouldRejectWeeklyHoursFromAnotherTenant() {

        var invalidHours =
                new WeeklyHours(

                        UUID.randomUUID(),

                        UUID.randomUUID(),

                        PROFESSIONAL,

                        TODAY.getDayOfWeek(),

                        LocalTime.of(9, 0),

                        LocalTime.of(17, 0)
                );

        configure(

                new OccupancyDashboardQueryPort.Snapshot(

                        List.of(PROFESSIONAL),

                        List.of(invalidHours),

                        List.of(),

                        List.of()
                )
        );

        assertThrows(

                IllegalStateException.class,

                () -> service.summarize(

                        TENANT,

                        filter(TODAY, TODAY, null)
                )
        );
    }

    private void configureTenant() {

        when(
                tenants.findTimezone(TENANT)
        ).thenReturn(
                Optional.of(ZONE)
        );

        when(
                databaseTime.now()
        ).thenReturn(NOW);
    }

    private void configure(
            OccupancyDashboardQueryPort.Snapshot snapshot
    ) {

        configureTenant();

        when(
                queries.load(any())
        ).thenReturn(snapshot);
    }

    private OccupancyDashboardQueryPort.Snapshot emptySnapshot() {

        return new OccupancyDashboardQueryPort.Snapshot(

                List.of(),

                List.of(),

                List.of(),

                List.of()
        );
    }

    private OccupancyFilter filter(

            LocalDate from,

            LocalDate to,

            UUID professionalId

    ) {

        return new OccupancyFilter(

                new DashboardPeriod(from, to),

                professionalId
        );
    }

    private WeeklyHours hours(

            UUID professionalId,

            int start,

            int end

    ) {

        return new WeeklyHours(

                UUID.randomUUID(),

                TENANT,

                professionalId,

                TODAY.getDayOfWeek(),

                LocalTime.of(start, 0),

                LocalTime.of(end, 0)
        );
    }

    private InstantInterval interval(
            int start,
            int end
    ) {

        return new InstantInterval(

                TODAY.atTime(start, 0)
                        .atZone(ZONE)
                        .toInstant(),

                TODAY.atTime(end, 0)
                        .atZone(ZONE)
                        .toInstant()
        );
    }

    private long minutes(long value) {

        return value * 60_000;
    }
}
