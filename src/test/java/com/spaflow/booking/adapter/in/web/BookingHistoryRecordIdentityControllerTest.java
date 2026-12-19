package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.FindBookingHistoryUseCase;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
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

class BookingHistoryRecordIdentityControllerTest {
    private final UUID tenant = UUID.randomUUID();
    private final UUID booking = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();
    private final UUID customer = UUID.randomUUID();
    private final Authentication authentication = mock(Authentication.class);
    private final FindBookingHistoryUseCase useCase = mock(FindBookingHistoryUseCase.class);
    private final BusinessRecordNumberQueryPort numbers = mock(BusinessRecordNumberQueryPort.class);
    private final TenantMemberIdentityQueryPort members = mock(TenantMemberIdentityQueryPort.class);
    private final RecordIdentityQueryPort identities = mock(RecordIdentityQueryPort.class);
    private final TenantPermissionGuard guard = mock(TenantPermissionGuard.class);
    private final Jwt jwt = Jwt.withTokenValue("test").header("alg", "RS256")
            .subject(user.toString()).claim("tenant_id", tenant.toString()).build();
    private final BookingHistoryController controller =
            new BookingHistoryController(useCase, numbers, members, identities, guard);

    private BookingStatusHistory event(UUID eventTenant, UUID eventBooking, BookingActorType type) {
        return new BookingStatusHistory(UUID.randomUUID(), eventTenant, eventBooking,
                null, BookingStatus.CONFIRMED, type == BookingActorType.ADMIN_USER ? user : null,
                null, Instant.parse("2026-12-18T10:00:00Z"), type,
                type == BookingActorType.PUBLIC_CUSTOMER ? customer : null);
    }

    @Test
    void resolvesOnlyAuthorizedTenantActorIdentitiesAndKeepsTechnicalContract() {
        var admin = event(tenant, booking, BookingActorType.ADMIN_USER);
        var client = event(tenant, booking, BookingActorType.PUBLIC_CUSTOMER);
        var system = event(tenant, booking, BookingActorType.SYSTEM);
        var legacy = event(tenant, booking, BookingActorType.LEGACY_UNSPECIFIED);
        when(useCase.execute(tenant, booking)).thenReturn(List.of(admin, client, system, legacy));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking))
                .thenReturn("9223372036854775807");
        when(guard.canForTenant(authentication, "tenant.users.read", tenant)).thenReturn(true);
        when(guard.canForTenant(authentication, "tenant.customers.read", tenant)).thenReturn(true);
        when(members.findByUserIds(tenant, List.of(user))).thenReturn(Map.of(user, new MemberIdentity("7", "Maria Silva")));
        when(identities.tenantCustomers(tenant, List.of(customer)))
                .thenReturn(Map.of(customer, new Identity("12", "Ana Souza")));

        var response = controller.findHistory(authentication, jwt, booking).getBody();
        assertNotNull(response);
        assertEquals(4, response.size());
        assertEquals(admin.id(), response.get(0).id());
        assertEquals(user, response.get(0).changedBy());
        assertEquals("9223372036854775807", response.get(0).bookingRecordNumber());
        assertEquals(new Identity("7", "Maria Silva"), response.get(0).actorIdentity());
        assertEquals(customer, response.get(1).actorCustomerId());
        assertEquals(new Identity("12", "Ana Souza"), response.get(1).actorIdentity());
        assertNull(response.get(2).actorIdentity());
        assertNull(response.get(3).actorIdentity());
        verify(members).findByUserIds(tenant, List.of(user));
        verify(identities).tenantCustomers(tenant, List.of(customer));
        verifyNoMoreInteractions(members, identities);
    }

    @Test
    void doesNotFetchActorsWithoutComplementaryPermissions() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, booking, BookingActorType.ADMIN_USER),
                event(tenant, booking, BookingActorType.PUBLIC_CUSTOMER)));
        when(numbers.tenantNumber(TenantRecordType.BOOKING, tenant, booking)).thenReturn("15");
        var response = controller.findHistory(authentication, jwt, booking).getBody();
        assertNotNull(response);
        assertEquals(2, response.size());
        assertTrue(response.stream().allMatch(item -> item.actorIdentity() == null));
        verifyNoInteractions(members, identities);
    }

    @Test
    void rejectsHistoryFromOtherTenantBeforeAnyProjection() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(UUID.randomUUID(), booking, BookingActorType.ADMIN_USER)));
        assertThrows(IllegalStateException.class,
                () -> controller.findHistory(authentication, jwt, booking));
        verifyNoInteractions(numbers, members, identities, guard);
    }

    @Test
    void rejectsHistoryOfAnotherBookingBeforeAnyProjection() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of(
                event(tenant, UUID.randomUUID(), BookingActorType.PUBLIC_CUSTOMER)));
        assertThrows(IllegalStateException.class,
                () -> controller.findHistory(authentication, jwt, booking));
        verifyNoInteractions(numbers, members, identities, guard);
    }

    @Test
    void preservesEmptyHistoryAndDoesNotQueryIdentities() {
        when(useCase.execute(tenant, booking)).thenReturn(List.of());
        assertEquals(List.of(), controller.findHistory(authentication, jwt, booking).getBody());
        verifyNoInteractions(numbers, members, identities, guard);
    }
}
