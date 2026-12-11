package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerPortalView;
import com.spaflow.customer.application.port.out.CustomerPortalQueryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerPortalQueryApplicationServiceTest {

    private CustomerPortalQueryPort queries;

    private CustomerPortalQueryApplicationService service;

    private UUID userId;
    private UUID tenantId;

    @BeforeEach
    void setUp() {
        queries = mock(CustomerPortalQueryPort.class);

        service = new CustomerPortalQueryApplicationService(
                queries
        );

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
    }

    @Test
    void shouldFindOwnProfile() {

        Instant now = Instant.now();

        var profile = new CustomerPortalView.Profile(
                userId,
                "Cliente SpaFlow",
                "cliente@spaflow.test",
                now,
                now
        );

        when(queries.findProfile(userId))
                .thenReturn(Optional.of(profile));

        assertEquals(
                profile,
                service.profile(userId).orElseThrow()
        );

        verify(queries).findProfile(userId);
    }

    @Test
    void shouldReturnEmptyProfileWhenUnavailable() {

        when(queries.findProfile(userId))
                .thenReturn(Optional.empty());

        assertTrue(
                service.profile(userId).isEmpty()
        );
    }

    @Test
    void shouldListSpasWithPagination() {

        when(queries.findSpas(userId, 21, 40L))
                .thenReturn(List.of());

        var result = service.spas(userId, 2, 20);

        assertTrue(result.items().isEmpty());
        assertEquals(2, result.page());
        assertEquals(20, result.size());
        assertFalse(result.hasNext());

        verify(queries).findSpas(
                userId,
                21,
                40L
        );
    }

    @Test
    void shouldDetectNextPage() {

        Instant now = Instant.now();

        var spaA = new CustomerPortalView.Spa(
                UUID.randomUUID(),
                "Spa A",
                "spa-a",
                "ACTIVE",
                now
        );

        var spaB = new CustomerPortalView.Spa(
                UUID.randomUUID(),
                "Spa B",
                "spa-b",
                "ACTIVE",
                now
        );

        when(queries.findSpas(userId, 2, 0L))
                .thenReturn(List.of(spaA, spaB));

        var result = service.spas(userId, 0, 1);

        assertEquals(List.of(spaA), result.items());
        assertTrue(result.hasNext());
    }

    @Test
    void shouldListBookingsAcrossLinkedSpas() {

        when(queries.findBookings(
                userId,
                null,
                21,
                0L
        )).thenReturn(List.of());

        var result = service.bookings(
                userId,
                null,
                0,
                20
        );

        assertTrue(result.items().isEmpty());

        verify(queries).findBookings(
                userId,
                null,
                21,
                0L
        );
    }

    @Test
    void shouldFilterBookingsByTenant() {

        when(queries.findBookings(
                userId,
                tenantId,
                11,
                10L
        )).thenReturn(List.of());

        service.bookings(
                userId,
                tenantId,
                1,
                10
        );

        verify(queries).findBookings(
                userId,
                tenantId,
                11,
                10L
        );
    }

    @Test
    void shouldQueryBookingUsingUserAndBookingIds() {

        UUID bookingId = UUID.randomUUID();

        when(queries.findBooking(userId, bookingId))
                .thenReturn(Optional.empty());

        assertTrue(
                service.booking(userId, bookingId)
                        .isEmpty()
        );

        verify(queries).findBooking(
                userId,
                bookingId
        );
    }

    @Test
    void shouldListPaymentsAcrossLinkedSpas() {

        when(queries.findPayments(
                userId,
                null,
                21,
                0L
        )).thenReturn(List.of());

        service.payments(
                userId,
                null,
                0,
                20
        );

        verify(queries).findPayments(
                userId,
                null,
                21,
                0L
        );
    }

    @Test
    void shouldFilterPaymentsByTenant() {

        when(queries.findPayments(
                userId,
                tenantId,
                11,
                20L
        )).thenReturn(List.of());

        service.payments(
                userId,
                tenantId,
                2,
                10
        );

        verify(queries).findPayments(
                userId,
                tenantId,
                11,
                20L
        );
    }

    @Test
    void shouldQueryPaymentUsingUserAndPaymentIds() {

        UUID paymentId = UUID.randomUUID();

        when(queries.findPayment(userId, paymentId))
                .thenReturn(Optional.empty());

        assertTrue(
                service.payment(userId, paymentId)
                        .isEmpty()
        );

        verify(queries).findPayment(
                userId,
                paymentId
        );
    }

    @ParameterizedTest
    @CsvSource({
            "-1,20",
            "10001,20",
            "0,0",
            "0,-1",
            "0,101"
    })
    void shouldRejectInvalidPagination(
            int page,
            int size
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.spas(userId, page, size)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.bookings(
                        userId,
                        tenantId,
                        page,
                        size
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.payments(
                        userId,
                        tenantId,
                        page,
                        size
                )
        );

        verifyNoInteractions(queries);
    }

    @Test
    void shouldAcceptMaximumPageSize() {

        when(queries.findSpas(
                userId,
                101,
                0L
        )).thenReturn(List.of());

        var result = service.spas(
                userId,
                0,
                100
        );

        assertEquals(100, result.size());

        verify(queries).findSpas(
                userId,
                101,
                0L
        );
    }

    @Test
    void shouldRejectMissingUserIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> service.profile(null)
        );

        assertThrows(
                NullPointerException.class,
                () -> service.spas(null, 0, 20)
        );

        verifyNoInteractions(queries);
    }
}
