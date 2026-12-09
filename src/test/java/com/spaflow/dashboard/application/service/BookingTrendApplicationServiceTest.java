package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.out.BookingTrendQueryPort;
import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookingTrendApplicationServiceTest {

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW =
            Instant.parse("2026-12-08T18:00:00Z");

    private static final UUID TENANT =
            UUID.randomUUID();

    @Mock
    private DashboardTenantQueryPort tenants;

    @Mock
    private BookingTrendQueryPort queries;

    @Mock
    private DatabaseTimePort databaseTime;

    private BookingTrendApplicationService service;

    @BeforeEach
    void setUp() {

        service = new BookingTrendApplicationService(

                tenants,

                queries,

                databaseTime
        );
    }

    @Test
    void shouldFillMissingDailyBuckets() {

        configure(

                List.of(

                        bucket(
                                "2026-12-02",
                                5
                        )
                )
        );

        BookingTrend trend = service.summarize(

                TENANT,

                filter(
                        "2026-12-01",
                        "2026-12-03"
                ),

                DashboardGranularity.DAY
        );

        assertEquals(
                3,
                trend.points().size()
        );

        assertEquals(
                0,
                trend.points().get(0)
                        .bookings().total()
        );

        assertEquals(
                5,
                trend.points().get(1)
                        .bookings().total()
        );

        assertEquals(
                0,
                trend.points().get(2)
                        .bookings().total()
        );

        assertEquals(
                NOW,
                trend.generatedAt()
        );
    }

    @Test
    void shouldReturnEmptyIndicatorsForAllDays() {

        configure(List.of());

        BookingTrend trend = service.summarize(

                TENANT,

                filter(
                        "2026-12-01",
                        "2026-12-05"
                ),

                DashboardGranularity.DAY
        );

        assertEquals(
                5,
                trend.points().size()
        );

        assertTrue(

                trend.points()
                        .stream()
                        .allMatch(
                                point -> point.bookings()
                                        .total() == 0
                        )
        );
    }

    @Test
    void shouldClipWeeklyBucketsToRequestedPeriod() {

        configure(

                List.of(

                        bucket(
                                "2026-11-30",
                                4
                        ),

                        bucket(
                                "2026-12-07",
                                8
                        )
                )
        );

        BookingTrend trend = service.summarize(

                TENANT,

                filter(
                        "2026-12-03",
                        "2026-12-10"
                ),

                DashboardGranularity.WEEK
        );

        assertEquals(
                2,
                trend.points().size()
        );

        assertEquals(

                LocalDate.parse("2026-12-03"),

                trend.points().get(0).from()
        );

        assertEquals(

                LocalDate.parse("2026-12-06"),

                trend.points().get(0).to()
        );

        assertEquals(

                LocalDate.parse("2026-12-07"),

                trend.points().get(1).from()
        );

        assertEquals(

                LocalDate.parse("2026-12-10"),

                trend.points().get(1).to()
        );

        assertEquals(

                8,

                trend.points().get(1)
                        .bookings().total()
        );
    }

    @Test
    void shouldFillMissingMonthlyBuckets() {

        configure(

                List.of(

                        bucket(
                                "2026-11-01",
                                7
                        ),

                        bucket(
                                "2027-01-01",
                                9
                        )
                )
        );

        BookingTrend trend = service.summarize(

                TENANT,

                filter(
                        "2026-11-15",
                        "2027-01-10"
                ),

                DashboardGranularity.MONTH
        );

        assertEquals(
                3,
                trend.points().size()
        );

        assertEquals(

                LocalDate.parse("2026-11-15"),

                trend.points().get(0).from()
        );

        assertEquals(

                0,

                trend.points().get(1)
                        .bookings().total()
        );

        assertEquals(

                LocalDate.parse("2027-01-10"),

                trend.points().get(2).to()
        );
    }

    @Test
    void shouldForwardTenantFiltersAndTimezone() {

        configure(List.of());

        UUID professionalId =
                UUID.randomUUID();

        UUID serviceId =
                UUID.randomUUID();

        OperationalDashboardFilter filter =
                new OperationalDashboardFilter(

                        new DashboardPeriod(

                                LocalDate.parse("2026-12-01"),

                                LocalDate.parse("2026-12-10")
                        ),

                        professionalId,

                        serviceId
                );

        service.summarize(

                TENANT,

                filter,

                DashboardGranularity.WEEK
        );

        ArgumentCaptor<BookingTrendQueryPort.Query>
                captor = ArgumentCaptor.forClass(
                BookingTrendQueryPort.Query.class
        );

        verify(queries).summarize(
                captor.capture()
        );

        var query = captor.getValue();

        assertEquals(
                TENANT,
                query.tenantId()
        );

        assertEquals(
                professionalId,
                query.professionalId()
        );

        assertEquals(
                serviceId,
                query.serviceId()
        );

        assertEquals(
                ZONE,
                query.timezone()
        );

        assertEquals(

                DashboardGranularity.WEEK,

                query.granularity()
        );

        assertEquals(

                Instant.parse("2026-12-01T03:00:00Z"),

                query.fromInclusive()
        );

        assertEquals(

                Instant.parse("2026-12-11T03:00:00Z"),

                query.toExclusive()
        );

        verify(databaseTime).now();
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

                        filter(
                                "2026-12-01",
                                "2026-12-10"
                        ),

                        DashboardGranularity.DAY
                )
        );

        verifyNoInteractions(
                queries,
                databaseTime
        );
    }

    @Test
    void shouldRejectDuplicateBuckets() {

        configure(

                List.of(

                        bucket(
                                "2026-12-01",
                                2
                        ),

                        bucket(
                                "2026-12-01",
                                3
                        )
                )
        );

        assertThrows(

                IllegalStateException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                "2026-12-01",
                                "2026-12-03"
                        ),

                        DashboardGranularity.DAY
                )
        );
    }

    @Test
    void shouldRejectBucketOutsidePeriod() {

        configure(

                List.of(

                        bucket(
                                "2026-11-30",
                                2
                        )
                )
        );

        assertThrows(

                IllegalStateException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                "2026-12-01",
                                "2026-12-03"
                        ),

                        DashboardGranularity.DAY
                )
        );
    }

    @Test
    void shouldRejectMisalignedWeeklyBucket() {

        configure(

                List.of(

                        bucket(
                                "2026-12-08",
                                2
                        )
                )
        );

        assertThrows(

                IllegalStateException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                "2026-12-07",
                                "2026-12-13"
                        ),

                        DashboardGranularity.WEEK
                )
        );
    }

    @Test
    void shouldRejectNullGranularity() {

        assertThrows(

                NullPointerException.class,

                () -> service.summarize(

                        TENANT,

                        filter(
                                "2026-12-01",
                                "2026-12-03"
                        ),

                        null
                )
        );

        verifyNoInteractions(
                tenants,
                queries,
                databaseTime
        );
    }

    private void configure(
            List<BookingTrendQueryPort.Bucket> buckets
    ) {

        when(
                tenants.findTimezone(TENANT)
        ).thenReturn(
                Optional.of(ZONE)
        );

        when(
                databaseTime.now()
        ).thenReturn(NOW);

        when(
                queries.summarize(any())
        ).thenReturn(buckets);
    }

    private OperationalDashboardFilter filter(

            String from,

            String to

    ) {

        return new OperationalDashboardFilter(

                new DashboardPeriod(

                        LocalDate.parse(from),

                        LocalDate.parse(to)
                ),

                null,

                null
        );
    }

    private BookingTrendQueryPort.Bucket bucket(

            String date,

            long completed

    ) {

        return new BookingTrendQueryPort.Bucket(

                LocalDate.parse(date),

                new BookingStatusSummary(

                        0,

                        0,

                        completed,

                        0,

                        0,

                        0
                )
        );
    }
}
