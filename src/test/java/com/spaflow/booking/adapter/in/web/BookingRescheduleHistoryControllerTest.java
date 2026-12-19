package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.ListBookingReschedulesUseCase;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort.Identity;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort.MemberIdentity;
import com.spaflow.shared.security.TenantPermissionGuard;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BookingRescheduleHistoryControllerTest {
    private final UUID tenant = UUID.randomUUID();
    private final UUID booking = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID customer = UUID.randomUUID();
    private final Authentication authentication = mock(Authentication.class);
    private final ListBookingReschedulesUseCase useCase = mock(ListBookingReschedulesUseCase.class);
    private final BusinessRecordNumberQueryPort numbers = mock(BusinessRecordNumberQueryPort.class);
    private final TenantMemberIdentityQueryPort members = mock(TenantMemberIdentityQueryPort.class);
    private final RecordIdentityQueryPort identities = mock(RecordIdentityQueryPort.class);
    private final TenantPermissionGuard guard = mock(TenantPermissionGuard.class);
    private final Jwt jwt = Jwt.withTokenValue("test").header("alg", "RS256")
            .subject(user.toString()).claim("tenant_id", tenant.toString()).build();
    private final BookingRescheduleHistoryController controller =
            new BookingRescheduleHistoryController(useCase, numbers, members, identities, guard);

    private BookingRescheduleHistory event(UUID eventTenant, UUID eventBooking, BookingActorType type) {
        Instant start = Instant.parse("2040-01-01T12:00:00Z");
        return new BookingRescheduleHistory(UUID.randomUUID(), eventTenant, eventBooking,
                start, start.plusSeconds(3600), start.plusSeconds(7200), start.plusSeconds(10800),
                type == BookingActorType.ADMIN_USER ? user : null, "Solicitação de horário",
                Instant.parse("2040-01-01T10:00:00Z"), type,
                type == BookingActorType.PUBLIC_CUSTOMER ? customer : null);
    }

    @Test
    void preservesHistoryFieldsAndEnrichesOnlyAuthorizedActorsInBatch() {
        var admin = event(tenant, booking, BookingActorType.ADMIN_USER);
        var client = event(tenant, booking, BookingActorType.PUBLIC_CUSTOMER);
        var system = event(tenant, booking, BookingActorType.SYSTEM);
        var legacy = event(tenant, booking, BookingActorType.LEGACY_UNSPECIFIED);
        var repeated = event(tenant, booking, BookingActorType.ADMIN_USER);
        when(useCase.execute(tenant, booking)).thenReturn(List.of(admin, client, system, legacy, repeated));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking))
                .thenReturn("9223372036854775807");
        when(guard.canForTenant(authentication, "tenant.users.read", tenant)).thenReturn(true);
        when(guard.canForTenant(authentication, "tenant.customers.read", tenant)).thenReturn(true);
        when(members.findByUserIds(tenant, List.of(user)))
                .thenReturn(Map.of(user, new MemberIdentity("7", "Maria Silva")));
        when(identities.tenantCustomers(tenant, List.of(customer)))
                .thenReturn(Map.of(customer, new Identity("12", "Ana Souza")));

        var result = controller.findReschedules(authentication, jwt, booking);
        var response = result.getBody();
        assertNotNull(response);
        assertEquals(5, response.size());
        assertEquals("no-store", result.getHeaders().getCacheControl());
        assertEquals(admin.id(), response.get(0).id());
        assertEquals(booking, response.get(0).bookingId());
        assertEquals(admin.previousStartAt(), response.get(0).previousStart());
        assertEquals(admin.previousEndAt(), response.get(0).previousEnd());
        assertEquals(admin.newStartAt(), response.get(0).newStart());
        assertEquals(admin.newEndAt(), response.get(0).newEnd());
        assertEquals(admin.changedAt(), response.get(0).changedAt());
        assertEquals(admin.reason(), response.get(0).reason());
        assertEquals(user, response.get(0).changedBy());
        assertEquals("9223372036854775807", response.get(0).bookingRecordNumber());
        assertEquals(new Identity("7", "Maria Silva"), response.get(0).actorIdentity());
        assertEquals(customer, response.get(1).actorCustomerId());
        assertEquals(new Identity("12", "Ana Souza"), response.get(1).actorIdentity());
        assertNull(response.get(2).actorIdentity());
        assertNull(response.get(3).actorIdentity());
        assertEquals(repeated.id(), response.get(4).id());
        verify(numbers).tenantNumber(TenantRecordType.BOOKING, tenant, booking);
        verify(members).findByUserIds(tenant, List.of(user));
        verify(identities).tenantCustomers(tenant, List.of(customer));
        verifyNoMoreInteractions(numbers, members, identities);
    }

    @Test
    void doesNotQueryIdentitiesWhenComplementaryPermissionsAreDenied() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, booking, BookingActorType.ADMIN_USER),
                event(tenant, booking, BookingActorType.PUBLIC_CUSTOMER)));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking)).thenReturn("15");
        var response = controller.findReschedules(authentication, jwt, booking).getBody();
        assertNotNull(response);
        assertEquals(2, response.size());
        assertTrue(response.stream().allMatch(item -> item.actorIdentity() == null));
        verifyNoInteractions(members, identities);
    }

    @Test
    void resolvesCustomerIndependentlyFromUserPermission() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, booking, BookingActorType.ADMIN_USER),
                event(tenant, booking, BookingActorType.PUBLIC_CUSTOMER)));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking)).thenReturn("16");
        when(guard.canForTenant(authentication, "tenant.customers.read", tenant)).thenReturn(true);
        when(identities.tenantCustomers(tenant, List.of(customer)))
                .thenReturn(Map.of(customer, new Identity("12", "Ana Souza")));
        var response = controller.findReschedules(authentication, jwt, booking).getBody();
        assertNotNull(response);
        assertNull(response.get(0).actorIdentity());
        assertEquals(new Identity("12", "Ana Souza"), response.get(1).actorIdentity());
        verifyNoInteractions(members);
    }

    @Test
    void leavesMissingHistoricalMembershipUnresolvedWithoutGlobalLookup() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, booking, BookingActorType.ADMIN_USER)));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking)).thenReturn("21");
        when(guard.canForTenant(authentication, "tenant.users.read", tenant)).thenReturn(true);
        when(members.findByUserIds(tenant, List.of(user))).thenReturn(Map.of());
        var response = controller.findReschedules(authentication, jwt, booking).getBody();
        assertNotNull(response);
        assertNull(response.getFirst().actorIdentity());
        assertEquals(user, response.getFirst().changedBy());
        verifyNoInteractions(identities);
    }

    @Test
    void rejectsCrossTenantHistoryBeforeProjection() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(UUID.randomUUID(), booking, BookingActorType.ADMIN_USER)));
        assertThrows(IllegalStateException.class,
                () -> controller.findReschedules(authentication, jwt, booking));
        verifyNoInteractions(numbers, guard, members, identities);
    }

    @Test
    void rejectsHistoryOfAnotherBookingBeforeProjection() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, UUID.randomUUID(), BookingActorType.PUBLIC_CUSTOMER)));
        assertThrows(IllegalStateException.class,
                () -> controller.findReschedules(authentication, jwt, booking));
        verifyNoInteractions(numbers, guard, members, identities);
    }

    @Test
    void returnsEmptyHistoryWithoutProjection() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of());
        assertEquals(List.of(), controller.findReschedules(authentication, jwt, booking).getBody());
        verifyNoInteractions(numbers, guard, members, identities);
    }

    @Test
    void preservesNotFoundWithoutProjection() {
        when(useCase.execute(tenant, booking)).thenThrow(new BookingNotFoundException());
        assertThrows(BookingNotFoundException.class,
                () -> controller.findReschedules(authentication, jwt, booking));
        verifyNoInteractions(numbers, guard, members, identities);
    }
}
