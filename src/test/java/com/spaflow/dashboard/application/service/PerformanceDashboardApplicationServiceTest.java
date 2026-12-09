package com.spaflow.dashboard.application.service;

import com.spaflow.dashboard.application.port.out.DashboardTenantQueryPort;
import com.spaflow.dashboard.application.port.out.PerformanceDashboardQueryPort;
import com.spaflow.dashboard.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PerformanceDashboardApplicationServiceTest {

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW =
            Instant.parse("2026-12-08T18:00:00Z");

    @Mock
    private DashboardTenantQueryPort tenantQuery;

    @Mock
    private PerformanceDashboardQueryPort query;

    @Mock
    private DatabaseTimePort databaseTime;

    @InjectMocks
    private PerformanceDashboardApplicationService service;

    private UUID tenantId;

    private UUID professionalId;

    private UUID serviceId;

    private DashboardPeriod period;

    private OperationalDashboardFilter filter;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        professionalId = UUID.randomUUID();

        serviceId = UUID.randomUUID();

        period = new DashboardPeriod(

                LocalDate.of(2026, 12, 1),

                LocalDate.of(2026, 12, 7)
        );

        filter = new OperationalDashboardFilter(

                period,

                professionalId,

                serviceId
        );
    }

    @Test
    void shouldSummarizeServices() {

        availableTenant();

        var item = performanceItem(serviceId);

        when(query.summarizeServices(any()))

                .thenReturn(List.of(item));

        var result = service.summarizeServices(

                tenantId,

                filter
        );

        assertThat(result.data())
                .containsExactly(item);

        assertThat(result.generatedAt())
                .isEqualTo(NOW);

        assertThat(result.timezone())
                .isEqualTo(ZONE);
    }

    @Test
    void shouldSummarizeProfessionals() {

        availableTenant();

        var item = performanceItem(professionalId);

        when(query.summarizeProfessionals(any()))

                .thenReturn(List.of(item));

        var result = service.summarizeProfessionals(

                tenantId,

                filter
        );

        assertThat(result.data())
                .containsExactly(item);
    }

    @Test
    void shouldForwardTenantAndFilters() {

        availableTenant();

        when(query.summarizeServices(any()))

                .thenReturn(List.of());

        service.summarizeServices(

                tenantId,

                filter
        );

        var captor = ArgumentCaptor.forClass(
                PerformanceDashboardQueryPort.Query.class
        );

        verify(query).summarizeServices(
                captor.capture()
        );

        var request = captor.getValue();

        assertThat(request.tenantId())
                .isEqualTo(tenantId);

        assertThat(request.professionalId())
                .isEqualTo(professionalId);

        assertThat(request.serviceId())
                .isEqualTo(serviceId);
    }

    @Test
    void shouldConvertPeriodToTenantTimezone() {

        availableTenant();

        when(query.summarizeServices(any()))

                .thenReturn(List.of());

        service.summarizeServices(

                tenantId,

                filter
        );

        var captor = ArgumentCaptor.forClass(
                PerformanceDashboardQueryPort.Query.class
        );

        verify(query).summarizeServices(
                captor.capture()
        );

        assertThat(captor.getValue().fromInclusive())

                .isEqualTo(
                        Instant.parse(
                                "2026-12-01T03:00:00Z"
                        )
                );

        assertThat(captor.getValue().toExclusive())

                .isEqualTo(
                        Instant.parse(
                                "2026-12-08T03:00:00Z"
                        )
                );
    }

    @Test
    void shouldSummarizeCustomersWithoutFilters() {

        availableTenant();

        var summary = new CustomerPerformanceSummary(

                2, 5, 4, 1, 3, 6
        );

        when(query.summarizeCustomers(any()))

                .thenReturn(summary);

        var result = service.summarizeCustomers(

                tenantId,

                period
        );

        assertThat(result.data())
                .isEqualTo(summary);

        assertThat(result.filter().professionalId())
                .isNull();

        assertThat(result.filter().serviceId())
                .isNull();

        var captor = ArgumentCaptor.forClass(
                PerformanceDashboardQueryPort.Query.class
        );

        verify(query).summarizeCustomers(
                captor.capture()
        );

        assertThat(captor.getValue().professionalId())
                .isNull();

        assertThat(captor.getValue().serviceId())
                .isNull();
    }

    @Test
    void shouldReturn168DemandBuckets() {

        availableTenant();

        when(query.summarizeDemand(any()))

                .thenReturn(List.of());

        var result = service.summarizeDemand(

                tenantId,

                filter
        );

        assertThat(result.data())
                .hasSize(168);

        assertThat(result.data().getFirst().dayOfWeek())
                .isEqualTo(DayOfWeek.MONDAY);

        assertThat(result.data().getFirst().hour())
                .isZero();

        assertThat(result.data().getLast().dayOfWeek())
                .isEqualTo(DayOfWeek.SUNDAY);

        assertThat(result.data().getLast().hour())
                .isEqualTo(23);
    }

    @Test
    void shouldPreserveExistingDemandBucket() {

        availableTenant();

        var item = new BookingDemandItem(

                DayOfWeek.WEDNESDAY,

                14,

                new BookingStatusSummary(

                        0, 2, 3, 0, 0, 0
                )
        );

        when(query.summarizeDemand(any()))

                .thenReturn(List.of(item));

        var result = service.summarizeDemand(

                tenantId,

                filter
        );

        assertThat(result.data())
                .contains(item);

        long total = result.data()

                .stream()

                .mapToLong(
                        value -> value.bookings().total()
                )

                .sum();

        assertThat(total)
                .isEqualTo(5);
    }

    @Test
    void shouldRejectDuplicateDemandBuckets() {

        availableTenant();

        var item = BookingDemandItem.empty(

                DayOfWeek.MONDAY,

                9
        );

        when(query.summarizeDemand(any()))

                .thenReturn(List.of(item, item));

        assertThatThrownBy(() ->
                service.summarizeDemand(
                        tenantId,
                        filter
                )
        ).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRejectUnavailableTenant() {

        when(tenantQuery.findTimezone(tenantId))

                .thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.summarizeServices(
                        tenantId,
                        filter
                )
        ).isInstanceOf(
                DashboardTenantUnavailableException.class
        );

        verifyNoInteractions(
                query,
                databaseTime
        );
    }

    @Test
    void shouldReturnImmutablePerformanceItems() {

        availableTenant();

        when(query.summarizeServices(any()))

                .thenReturn(List.of());

        var result = service.summarizeServices(

                tenantId,

                filter
        );

        assertThatThrownBy(() ->
                result.data().add(
                        performanceItem(serviceId)
                )
        ).isInstanceOf(
                UnsupportedOperationException.class
        );
    }

    private void availableTenant() {

        when(tenantQuery.findTimezone(tenantId))

                .thenReturn(Optional.of(ZONE));

        when(databaseTime.now())

                .thenReturn(NOW);
    }

    private PerformanceItem performanceItem(UUID id) {

        return new PerformanceItem(

                id,

                "Massagem Relaxante",

                new BookingStatusSummary(

                        0, 1, 2, 0, 0, 0
                ),

                120
        );
    }
}
