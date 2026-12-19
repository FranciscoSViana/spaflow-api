package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.FindBookingsUseCase;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.security.TenantPermissionGuard;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingRecordNumberControllerTest {
    private final UUID tenant = UUID.randomUUID();
    private final UUID customer = UUID.randomUUID();
    private final UUID professional = UUID.randomUUID();
    private final UUID bookingId = UUID.randomUUID();
    private final Authentication authentication = mock(Authentication.class);
    private final FindBookingsUseCase finder = mock(FindBookingsUseCase.class);
    private final BusinessRecordNumberQueryPort records = mock(BusinessRecordNumberQueryPort.class);
    private final TenantPermissionGuard guard = mock(TenantPermissionGuard.class);
    private final Jwt jwt = Jwt.withTokenValue("test").header("alg", "RS256")
            .subject(UUID.randomUUID().toString()).claim("tenant_id", tenant.toString()).build();
    private final BookingController controller = new BookingController(null, finder,
            null, null, null, null, null, null, null, null, records, guard);

    @Test
    void rejectsRecordFilterBeforeLookupWhenComplementaryPermissionIsMissing() {
        assertThrows(AccessDeniedException.class, () -> controller.findAll(
                authentication, jwt, null, null, null, null, null, 17L, null));
        verifyNoInteractions(finder, records);
    }

    @Test
    void resolvesRecordInAuthenticatedTenantAndReturnsMatchingNumbers() {
        when(guard.can(authentication, "tenant.customers.read")).thenReturn(true);
        when(records.findTenantRecordId(TenantRecordType.CUSTOMER, tenant, 17L)).thenReturn(Optional.of(customer));
        Instant start = Instant.parse("2040-01-02T10:00:00Z");
        Instant end = start.plusSeconds(3600);
        Booking booking = new Booking(bookingId, tenant, customer, professional, UUID.randomUUID(),
                start, end, start, end, BookingStatus.CONFIRMED, "Serviço", 60, 0, 0,
                BigDecimal.TEN, null, null, start, start, 0);
        when(finder.execute(tenant, customer, null, null, null, null)).thenReturn(List.of(booking));
        when(records.tenantNumbers(TenantRecordType.BOOKING, tenant, List.of(bookingId)))
                .thenReturn(Map.of(bookingId, "9223372036854775807"));
        when(records.tenantNumbers(TenantRecordType.CUSTOMER, tenant, List.of(customer)))
                .thenReturn(Map.of(customer, "17"));

        var result = controller.findAll(authentication, jwt, null, null, null, null, null, 17L, null).getBody();
        assertNotNull(result);
        assertEquals(1, result.size());
        var response = result.getFirst();
        assertEquals(bookingId, response.id());
        assertEquals("9223372036854775807", response.recordNumber());
        assertEquals("17", response.customerRecordNumber());
        assertNull(response.professionalRecordNumber());
        verify(records, never()).tenantNumbers(eq(TenantRecordType.PROFESSIONAL), any(), any());
    }

    @Test
    void absentNumberReturnsEmptyWithoutBroadeningQuery() {
        when(guard.can(authentication, "tenant.professionals.read")).thenReturn(true);
        when(records.findTenantRecordId(TenantRecordType.PROFESSIONAL, tenant, 99L)).thenReturn(Optional.empty());
        var response = controller.findAll(authentication, jwt, null, null, null, null, null, null, 99L);
        assertEquals(List.of(), response.getBody());
        verifyNoInteractions(finder);
    }

    @Test
    void refusesConflictingFilters() {
        when(guard.can(authentication, "tenant.customers.read")).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> controller.findAll(
                authentication, jwt, customer, null, null, null, null, 17L, null));
        verifyNoInteractions(finder, records);
    }
}
