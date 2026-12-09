package com.spaflow.report.application.service;

import com.spaflow.report.application.port.out.ReportCsvPort;
import com.spaflow.report.application.port.out.ReportQueryPort;
import com.spaflow.report.application.port.out.ReportTenantQueryPort;
import com.spaflow.report.domain.model.*;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class ReportApplicationServiceTest {

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final ZoneId ZONE =
            ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW =
            Instant.parse("2026-12-09T15:00:00Z");

    private static final ReportPeriod PERIOD =
            new ReportPeriod(
                    LocalDate.of(2026, 12, 1),
                    LocalDate.of(2026, 12, 31)
            );

    private static final BookingReportFilter BOOKINGS =
            new BookingReportFilter(
                    PERIOD, null, null, null, null
            );

    private static final FinancialReportFilter FINANCIAL =
            new FinancialReportFilter(
                    PERIOD, null, null
            );

    private static final ReportQueryPort.QueryContext CONTEXT =
            new ReportQueryPort.QueryContext(
                    TENANT_ID,
                    PERIOD.fromInclusive(ZONE),
                    PERIOD.toExclusive(ZONE)
            );

    private ReportTenantQueryPort tenantQuery;

    private ReportQueryPort query;

    private ReportCsvPort csv;

    private DatabaseTimePort databaseTime;

    private ReportApplicationService service;

    @BeforeEach
    void setUp() {

        tenantQuery = mock(ReportTenantQueryPort.class);

        query = mock(ReportQueryPort.class);

        csv = mock(ReportCsvPort.class);

        databaseTime = mock(DatabaseTimePort.class);

        service = new ReportApplicationService(
                tenantQuery,
                query,
                csv,
                databaseTime
        );

        when(tenantQuery.findTimezone(TENANT_ID))
                .thenReturn(Optional.of(ZONE));

        when(databaseTime.now())
                .thenReturn(NOW);
    }

    @Test
    void shouldReturnEmptyBookingPage() {

        when(query.countBookings(CONTEXT, BOOKINGS))
                .thenReturn(0L);

        when(query.findBookings(
                CONTEXT, BOOKINGS, 0L, 50
        )).thenReturn(List.of());

        var result = service.bookings(
                TENANT_ID,
                BOOKINGS,
                new ReportPagination(0, 50)
        );

        assertThat(result.totalElements()).isZero();

        assertThat(result.totalPages()).isZero();

        assertThat(result.hasNext()).isFalse();

        assertThat(result.items()).isEmpty();

        assertThat(result.generatedAt()).isEqualTo(NOW);

        assertThat(result.timezone()).isEqualTo(ZONE.getId());
    }

    @Test
    void shouldCalculateBookingPagination() {

        var items = Collections.nCopies(50, booking());

        when(query.countBookings(CONTEXT, BOOKINGS))
                .thenReturn(125L);

        when(query.findBookings(
                CONTEXT, BOOKINGS, 50L, 50
        )).thenReturn(items);

        var result = service.bookings(
                TENANT_ID,
                BOOKINGS,
                new ReportPagination(1, 50)
        );

        assertThat(result.page()).isEqualTo(1);

        assertThat(result.totalPages()).isEqualTo(3);

        assertThat(result.totalElements()).isEqualTo(125);

        assertThat(result.hasNext()).isTrue();

        assertThat(result.items()).hasSize(50);
    }

    @Test
    void shouldIdentifyLastFinancialPage() {

        when(query.countFinancial(CONTEXT, FINANCIAL))
                .thenReturn(101L);

        when(query.findFinancial(
                CONTEXT, FINANCIAL, 100L, 50
        )).thenReturn(List.of(movement()));

        var result = service.financial(
                TENANT_ID,
                FINANCIAL,
                new ReportPagination(2, 50)
        );

        assertThat(result.totalPages()).isEqualTo(3);

        assertThat(result.hasNext()).isFalse();

        assertThat(result.items()).hasSize(1);
    }

    @Test
    void shouldRejectUnavailableTenantForBookings() {

        when(tenantQuery.findTimezone(TENANT_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.bookings(
                TENANT_ID,
                BOOKINGS,
                new ReportPagination(0, 50)
        )).isInstanceOf(
                ReportTenantUnavailableException.class
        );

        verifyNoInteractions(query, csv);
    }

    @Test
    void shouldRejectUnavailableTenantForFinancialExport() {

        when(tenantQuery.findTimezone(TENANT_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.exportFinancial(
                TENANT_ID,
                FINANCIAL
        )).isInstanceOf(
                ReportTenantUnavailableException.class
        );

        verifyNoInteractions(query, csv);
    }

    @Test
    void shouldExportEmptyBookingReport() {

        byte[] expected = {1, 2, 3};

        when(query.findBookings(
                CONTEXT, BOOKINGS, 0L, 10_001
        )).thenReturn(List.of());

        when(csv.bookings(List.of(), ZONE))
                .thenReturn(expected);

        assertThat(service.exportBookings(
                TENANT_ID, BOOKINGS
        )).isEqualTo(expected);

        verify(query, never())
                .countBookings(any(), any());
    }

    @Test
    void shouldExportExactlyTenThousandBookings() {

        var items = Collections.nCopies(
                10_000, booking()
        );

        byte[] expected = {1, 2, 3};

        when(query.findBookings(
                CONTEXT, BOOKINGS, 0L, 10_001
        )).thenReturn(items);

        when(csv.bookings(items, ZONE))
                .thenReturn(expected);

        assertThat(service.exportBookings(
                TENANT_ID, BOOKINGS
        )).isEqualTo(expected);

        verify(csv).bookings(items, ZONE);
    }

    @Test
    void shouldRejectBookingExportAboveLimit() {

        var items = Collections.nCopies(
                10_001, booking()
        );

        when(query.findBookings(
                CONTEXT, BOOKINGS, 0L, 10_001
        )).thenReturn(items);

        assertThatThrownBy(() -> service.exportBookings(
                TENANT_ID, BOOKINGS
        ))
                .isInstanceOf(
                        ReportExportLimitExceededException.class
                )
                .satisfies(exception -> {

                    var error =
                            (ReportExportLimitExceededException)
                                    exception;

                    assertThat(error.limit())
                            .isEqualTo(10_000);
                });

        verifyNoInteractions(csv);
    }

    @Test
    void shouldExportExactlyTenThousandFinancialMovements() {

        var items = Collections.nCopies(
                10_000, movement()
        );

        byte[] expected = {4, 5, 6};

        when(query.findFinancial(
                CONTEXT, FINANCIAL, 0L, 10_001
        )).thenReturn(items);

        when(csv.financial(items, ZONE))
                .thenReturn(expected);

        assertThat(service.exportFinancial(
                TENANT_ID, FINANCIAL
        )).isEqualTo(expected);

        verify(csv).financial(items, ZONE);
    }

    @Test
    void shouldRejectFinancialExportAboveLimit() {

        var items = Collections.nCopies(
                10_001, movement()
        );

        when(query.findFinancial(
                CONTEXT, FINANCIAL, 0L, 10_001
        )).thenReturn(items);

        assertThatThrownBy(() -> service.exportFinancial(
                TENANT_ID, FINANCIAL
        )).isInstanceOf(
                ReportExportLimitExceededException.class
        );

        verifyNoInteractions(csv);
    }

    private BookingReportItem booking() {

        return new BookingReportItem(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Massagem Relaxante",
                UUID.randomUUID(),
                "Ana Oliveira",
                BookingReportStatus.COMPLETED,
                NOW,
                NOW.plusSeconds(3600),
                60,
                NOW.minusSeconds(86400)
        );
    }

    private FinancialReportItem movement() {

        return FinancialReportItem.of(
                UUID.randomUUID(),
                FinancialMovementType.CUSTOMER_PAYMENT,
                UUID.randomUUID(),
                null,
                NOW,
                "PIX",
                new BigDecimal("150.00")
        );
    }
}
