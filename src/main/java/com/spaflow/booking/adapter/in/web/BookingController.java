package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.RescheduleBookingRequest;
import com.spaflow.booking.adapter.in.web.dto.BookingRecordResponse;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.security.TenantPermissionGuard;
import org.springframework.security.access.AccessDeniedException;
import java.util.Map;
import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.usecase.*;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingController {

    private final CreateBookingUseCase createBookingUseCase;
    private final FindBookingsUseCase findBookingsUseCase;
    private final ConfirmBookingUseCase confirmBookingUseCase;
    private final CancelBookingUseCase cancelBookingUseCase;
    private final CompleteBookingUseCase completeBookingUseCase;
    private final MarkBookingNoShowUseCase markBookingNoShowUseCase;
    private final RescheduleBookingUseCase rescheduleBookingUseCase;
    private final ListBookingReschedulesUseCase listBookingReschedulesUseCase;
    private final CreateIdempotentBookingUseCase createIdempotentBookingUseCase;
    private final AuthorizeBookingPolicyOverrideUseCase authorizeOverrideUseCase;
    private final BusinessRecordNumberQueryPort recordNumbers;
    private final TenantPermissionGuard permissionGuard;

    public BookingController(
            CreateBookingUseCase createBookingUseCase,
            FindBookingsUseCase findBookingsUseCase,
            ConfirmBookingUseCase confirmBookingUseCase,
            CancelBookingUseCase cancelBookingUseCase, CompleteBookingUseCase completeBookingUseCase, MarkBookingNoShowUseCase markBookingNoShowUseCase, RescheduleBookingUseCase rescheduleBookingUseCase, ListBookingReschedulesUseCase listBookingReschedulesUseCase, CreateIdempotentBookingUseCase createIdempotentBookingUseCase, AuthorizeBookingPolicyOverrideUseCase authorizeOverrideUseCase,
            BusinessRecordNumberQueryPort recordNumbers, TenantPermissionGuard permissionGuard
    ) {
        this.createBookingUseCase = createBookingUseCase;
        this.findBookingsUseCase = findBookingsUseCase;
        this.confirmBookingUseCase = confirmBookingUseCase;
        this.cancelBookingUseCase = cancelBookingUseCase;
        this.completeBookingUseCase = completeBookingUseCase;
        this.markBookingNoShowUseCase = markBookingNoShowUseCase;
        this.rescheduleBookingUseCase = rescheduleBookingUseCase;
        this.listBookingReschedulesUseCase = listBookingReschedulesUseCase;
        this.createIdempotentBookingUseCase = createIdempotentBookingUseCase;
        this.authorizeOverrideUseCase = authorizeOverrideUseCase;
        this.recordNumbers = recordNumbers;
        this.permissionGuard = permissionGuard;
    }

    public record CreateBookingRequest(
            @NotNull UUID customerId,
            @NotNull UUID professionalId,
            @NotNull UUID serviceId,
            @NotNull Instant start,
            @Size(max = 1000) String customerMessage,
            Boolean overrideRequested,
            @Size(max = 500) String overrideReason
    ) {
        public CreateBookingRequest {
            overrideRequested =
                    Boolean.TRUE.equals(overrideRequested);
        }
    }

    public record CancelBookingRequest(
            Boolean overrideRequested,
            @Size(max = 500) String overrideReason
    ) {
        public CancelBookingRequest {
            overrideRequested =
                    Boolean.TRUE.equals(overrideRequested);
        }
    }

    @PostMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.create')"
    )
    public ResponseEntity<BookingRecordResponse> create(
            Authentication authentication,
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreateBookingRequest request
    ) {
        UUID tenantId = tenantId(jwt);

        if (key.startsWith("public-booking:")) {

            throw new IllegalArgumentException(
                    "Chave de idempotência inválida."
            );
        }

        BookingPolicyOverride override = authorizeOverrideUseCase.execute(
                authentication,
                tenantId,
                request.overrideRequested(),
                request.overrideReason()
        );

        var result = createIdempotentBookingUseCase.execute(
                tenantId,
                key,
                request.customerId(),
                request.professionalId(),
                request.serviceId(),
                request.start(),
                request.customerMessage(),
                actorId(jwt),
                override
        );

        return ResponseEntity
                .status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED)
                .body(response(tenantId, result.booking()));
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.read')"
    )
    public ResponseEntity<List<BookingRecordResponse>> findAll(
            Authentication authentication,
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID professionalId,
            @RequestParam(required = false) BookingStatus status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(required = false) Long customerRecordNumber,
            @RequestParam(required = false) Long professionalRecordNumber
    ) {
        UUID tenantId = tenantId(jwt);
        boolean customerRead = permissionGuard.can(authentication, "tenant.customers.read");
        boolean professionalRead = permissionGuard.can(authentication, "tenant.professionals.read");

        if ((customerRecordNumber != null && !customerRead)
                || (professionalRecordNumber != null && !professionalRead)) {
            throw new AccessDeniedException("Consulta complementar não autorizada.");
        }
        if ((customerRecordNumber != null && (customerRecordNumber <= 0 || customerId != null))
                || (professionalRecordNumber != null && (professionalRecordNumber <= 0 || professionalId != null))
                || (from != null && to != null && !from.isBefore(to))) {
            throw new IllegalArgumentException("Filtros de agendamento inválidos.");
        }

        if (customerRecordNumber != null) {
            var id = recordNumbers.findTenantRecordId(TenantRecordType.CUSTOMER, tenantId, customerRecordNumber);
            if (id.isEmpty()) return ResponseEntity.ok(List.of());
            customerId = id.get();
        }
        if (professionalRecordNumber != null) {
            var id = recordNumbers.findTenantRecordId(TenantRecordType.PROFESSIONAL, tenantId, professionalRecordNumber);
            if (id.isEmpty()) return ResponseEntity.ok(List.of());
            professionalId = id.get();
        }

        List<Booking> bookings = findBookingsUseCase.execute(tenantId, customerId, professionalId, status, from, to);
        var numbers = recordNumbers.tenantNumbers(TenantRecordType.BOOKING, tenantId,
                bookings.stream().map(Booking::id).toList());
        Map<UUID, String> customers = customerRead
                ? recordNumbers.tenantNumbers(TenantRecordType.CUSTOMER, tenantId,
                    bookings.stream().map(Booking::customerId).toList()) : Map.of();
        Map<UUID, String> professionals = professionalRead
                ? recordNumbers.tenantNumbers(TenantRecordType.PROFESSIONAL, tenantId,
                    bookings.stream().map(Booking::professionalId).toList()) : Map.of();

        return ResponseEntity.ok(bookings.stream().map(booking -> {
            if (!tenantId.equals(booking.tenantId())) {
                throw new IllegalStateException("Agendamento inconsistente.");
            }
            return BookingRecordResponse.from(booking,
                    BusinessRecordNumberQueryPort.requireNumber(numbers, booking.id()),
                    customers.get(booking.customerId()), professionals.get(booking.professionalId()));
        }).toList());
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.read')"
    )
    public ResponseEntity<BookingRecordResponse> findById(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(response(tenantId(jwt),
                findBookingsUseCase.findById(
                        tenantId(jwt),
                        id
                )
        ));
    }

    @PatchMapping("/{id}/confirm")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<BookingRecordResponse> confirm(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(response(tenantId(jwt),
                confirmBookingUseCase.execute(
                        tenantId(jwt),
                        id,
                        actorId(jwt)
                )
        ));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<BookingRecordResponse> cancel(
            Authentication authentication,
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody(required = false)
            CancelBookingRequest request
    ) {
        UUID tenantId = tenantId(jwt);

        boolean overrideRequested =
                request != null &&
                        Boolean.TRUE.equals(request.overrideRequested());

        String overrideReason =
                request == null ? null : request.overrideReason();

        BookingPolicyOverride override =
                authorizeOverrideUseCase.execute(
                        authentication,
                        tenantId,
                        overrideRequested,
                        overrideReason
                );

        Booking booking = cancelBookingUseCase.execute(
                tenantId,
                id,
                actorId(jwt),
                override
        );

        return ResponseEntity.ok(response(tenantId(jwt), booking));
    }

    @PatchMapping("/{id}/complete")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<BookingRecordResponse> complete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        Booking booking = completeBookingUseCase.execute(
                tenantId(jwt),
                id,
                actorId(jwt)
        );

        return ResponseEntity.ok(response(tenantId(jwt), booking));
    }

    @PatchMapping("/{id}/no-show")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<BookingRecordResponse> markNoShow(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        Booking booking = markBookingNoShowUseCase.execute(
                tenantId(jwt),
                id,
                actorId(jwt)
        );

        return ResponseEntity.ok(response(tenantId(jwt), booking));
    }

    @PatchMapping("/{id}/reschedule")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<BookingRecordResponse> reschedule(
            Authentication authentication,
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody RescheduleBookingRequest request
    ) {

        UUID tenantId = tenantId(jwt);
        UUID changedBy = actorId(jwt);

        BookingPolicyOverride override =
                authorizeOverrideUseCase.execute(
                        authentication,
                        tenantId,
                        request.overrideRequested(),
                        request.overrideReason()
                );

        Booking updated = rescheduleBookingUseCase.execute(
                tenantId,
                id,
                request.start(),
                changedBy,
                request.reason(),
                override
        );

        return ResponseEntity.ok(response(tenantId, updated));
    }

    private BookingRecordResponse response(UUID tenantId, Booking booking) {
        if (!tenantId.equals(booking.tenantId())) {
            throw new IllegalStateException("Agendamento inconsistente.");
        }
        return BookingRecordResponse.from(booking, recordNumbers.tenantNumber(
                TenantRecordType.BOOKING, tenantId, booking.id()), null, null);
    }

    private UUID tenantId(Jwt jwt) {
        return UUID.fromString(
                jwt.getClaimAsString("tenant_id")
        );
    }

    private UUID actorId(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
