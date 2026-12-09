package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.OperationalDashboardQueryPort;
import com.spaflow.dashboard.domain.model.BookingStatusSummary;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.OperationalDashboard;
import com.spaflow.dashboard.domain.model.OperationalDashboardFilter;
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
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OperationalDashboardApplicationServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW =
            Instant.parse(
                    "2026-12-08T18:00:00Z"
            );

    @Mock
    private DashboardTenantQueryPort tenants;

    @Mock
    private OperationalDashboardQueryPort queries;

    @Mock
    private DatabaseTimePort databaseTime;

    private OperationalDashboardApplicationService service;

    @BeforeEach
    void setUp() {

        service =
                new OperationalDashboardApplicationService(

                        tenants,

                        queries,

                        databaseTime
                );
    }

    @Test
    void shouldReturnOperationalDashboard() {

        OperationalDashboardFilter filter =
                createFilter(null, null);

        BookingStatusSummary bookings =
                new BookingStatusSummary(
                        2,
                        10,
                        20,
                        3,
                        1,
                        1
                );

        configureTenant();

        when(queries.summarize(any()))
                .thenReturn(
                        new OperationalDashboardQueryPort.Summary(
                                bookings,
                                5
                        )
                );

        OperationalDashboard result =
                service.summarize(
                        TENANT_ID,
                        filter
                );

        assertAll(

                () -> assertEquals(
                        filter,
                        result.filter()
                ),

                () -> assertEquals(
                        ZONE,
                        result.timezone()
                ),

                () -> assertEquals(
                        NOW,
                        result.generatedAt()
                ),

                () -> assertEquals(
                        bookings,
                        result.bookings()
                ),

                () -> assertEquals(
                        5L,
                        result.upcomingBookings()
                ),

                () -> assertEquals(
                        37L,
                        result.bookings().total()
                )
        );
    }

    @Test
    void shouldForwardTenantAndPeriodToQueryPort() {

        configureTenant();

        configureEmptySummary();

        service.summarize(
                TENANT_ID,
                createFilter(null, null)
        );

        ArgumentCaptor<OperationalDashboardQueryPort.Query>
                captor = ArgumentCaptor.forClass(
                OperationalDashboardQueryPort.Query.class
        );

        verify(queries).summarize(
                captor.capture()
        );

        var query = captor.getValue();

        assertAll(

                () -> assertEquals(
                        TENANT_ID,
                        query.tenantId()
                ),

                () -> assertEquals(
                        Instant.parse(
                                "2026-12-01T03:00:00Z"
                        ),
                        query.fromInclusive()
                ),

                () -> assertEquals(
                        Instant.parse(
                                "2027-01-01T03:00:00Z"
                        ),
                        query.toExclusive()
                ),

                () -> assertEquals(
                        NOW,
                        query.referenceTime()
                )
        );
    }

    @Test
    void shouldForwardProfessionalAndServiceFilters() {

        UUID professionalId =
                UUID.randomUUID();

        UUID serviceId =
                UUID.randomUUID();

        configureTenant();

        configureEmptySummary();

        service.summarize(

                TENANT_ID,

                createFilter(
                        professionalId,
                        serviceId
                )
        );

        ArgumentCaptor<OperationalDashboardQueryPort.Query>
                captor = ArgumentCaptor.forClass(
                OperationalDashboardQueryPort.Query.class
        );

        verify(queries).summarize(
                captor.capture()
        );

        assertEquals(
                professionalId,
                captor.getValue().professionalId()
        );

        assertEquals(
                serviceId,
                captor.getValue().serviceId()
        );
    }

    @Test
    void shouldReturnEmptyDashboardWhenNoBookingsExist() {

        configureTenant();

        configureEmptySummary();

        OperationalDashboard result =
                service.summarize(

                        TENANT_ID,

                        createFilter(null, null)
                );

        assertEquals(
                0L,
                result.bookings().total()
        );

        assertEquals(
                0L,
                result.upcomingBookings()
        );
    }

    @Test
    void shouldRejectUnavailableTenant() {

        when(tenants.findTimezone(TENANT_ID))
                .thenReturn(Optional.empty());

        assertThrows(

                DashboardTenantUnavailableException.class,

                () -> service.summarize(

                        TENANT_ID,

                        createFilter(null, null)
                )
        );

        verifyNoInteractions(
                queries,
                databaseTime
        );
    }

    @Test
    void shouldRejectNullTenant() {

        assertThrows(

                NullPointerException.class,

                () -> service.summarize(

                        null,

                        createFilter(null, null)
                )
        );

        verifyNoInteractions(
                tenants,
                queries,
                databaseTime
        );
    }

    @Test
    void shouldRejectNullFilter() {

        assertThrows(

                NullPointerException.class,

                () -> service.summarize(
                        TENANT_ID,
                        null
                )
        );

        verifyNoInteractions(
                tenants,
                queries,
                databaseTime
        );
    }

    @Test
    void shouldUseDatabaseTimeAsReference() {

        configureTenant();

        configureEmptySummary();

        OperationalDashboard result =
                service.summarize(

                        TENANT_ID,

                        createFilter(null, null)
                );

        verify(
                databaseTime,
                times(1)
        ).now();

        assertEquals(
                NOW,
                result.generatedAt()
        );
    }

    private void configureTenant() {

        when(tenants.findTimezone(TENANT_ID))
                .thenReturn(Optional.of(ZONE));

        when(databaseTime.now())
                .thenReturn(NOW);
    }

    private void configureEmptySummary() {

        when(queries.summarize(any()))
                .thenReturn(
                        new OperationalDashboardQueryPort.Summary(

                                BookingStatusSummary.empty(),

                                0
                        )
                );
    }

    private OperationalDashboardFilter createFilter(

            UUID professionalId,

            UUID serviceId

    ) {

        return new OperationalDashboardFilter(

                new DashboardPeriod(

                        LocalDate.of(2026, 12, 1),

                        LocalDate.of(2026, 12, 31)
                ),

                professionalId,

                serviceId
        );
    }
}
