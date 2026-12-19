package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.BookingRescheduleHistoryResponse;
import com.spaflow.booking.application.usecase.ListBookingReschedulesUseCase;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort.Identity;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort.MemberIdentity;
import com.spaflow.shared.security.TenantPermissionGuard;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Administrative read-only view of the existing rescheduling audit history. */
@RestController
@RequestMapping("/api/v1/bookings")
public class BookingRescheduleHistoryController {

    private final ListBookingReschedulesUseCase useCase;
    private final BusinessRecordNumberQueryPort numbers;
    private final TenantMemberIdentityQueryPort members;
    private final RecordIdentityQueryPort identities;
    private final TenantPermissionGuard guard;

    public BookingRescheduleHistoryController(
            ListBookingReschedulesUseCase useCase,
            BusinessRecordNumberQueryPort numbers,
            TenantMemberIdentityQueryPort members,
            RecordIdentityQueryPort identities,
            TenantPermissionGuard guard
    ) {
        this.useCase = useCase;
        this.numbers = numbers;
        this.members = members;
        this.identities = identities;
        this.guard = guard;
    }

    @GetMapping("/{id}/reschedules")
    @PreAuthorize("@tenantPermissionGuard.can(authentication, 'tenant.bookings.read')")
    public ResponseEntity<List<BookingRescheduleHistoryResponse>> findReschedules(
            Authentication authentication,
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        UUID tenantId = UUID.fromString(jwt.getClaimAsString("tenant_id"));

        // The existing use case verifies the booking within the authenticated tenant.
        List<BookingRescheduleHistory> history = useCase.execute(tenantId, id);

        // Reject a mismatched history before any complementary identity projection.
        if (history.stream().anyMatch(event ->
                !tenantId.equals(event.tenantId()) || !id.equals(event.bookingId()))) {
            throw new IllegalStateException("Histórico de reagendamento inconsistente.");
        }

        if (history.isEmpty()) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(List.of());
        }

        String bookingNumber = numbers.tenantNumber(TenantRecordType.BOOKING, tenantId, id);

        var userIds = history.stream()
                .filter(event -> event.actorType() == BookingActorType.ADMIN_USER)
                .map(BookingRescheduleHistory::changedBy)
                .distinct().toList();

        var customerIds = history.stream()
                .filter(event -> event.actorType() == BookingActorType.PUBLIC_CUSTOMER)
                .map(BookingRescheduleHistory::actorCustomerId)
                .distinct().toList();

        // The booking permission does not imply permission to consult user/customer identities.
        Map<UUID, MemberIdentity> users = !userIds.isEmpty()
                && guard.canForTenant(authentication, "tenant.users.read", tenantId)
                ? members.findByUserIds(tenantId, userIds) : Map.of();
        Map<UUID, Identity> customers = !customerIds.isEmpty()
                && guard.canForTenant(authentication, "tenant.customers.read", tenantId)
                ? identities.tenantCustomers(tenantId, customerIds) : Map.of();

        var response = history.stream().map(event -> {
            Identity actor = switch (event.actorType()) {
                case ADMIN_USER -> {
                    MemberIdentity member = users.get(event.changedBy());
                    yield member == null ? null : new Identity(member.recordNumber(), member.fullName());
                }
                case PUBLIC_CUSTOMER -> customers.get(event.actorCustomerId());
                case SYSTEM, LEGACY_UNSPECIFIED -> null;
            };
            return BookingRescheduleHistoryResponse.from(event, bookingNumber, actor);
        }).toList();

        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
    }
}
