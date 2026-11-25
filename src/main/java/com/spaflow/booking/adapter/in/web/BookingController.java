package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.RescheduleBookingRequest;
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

    public BookingController(
            CreateBookingUseCase createBookingUseCase,
            FindBookingsUseCase findBookingsUseCase,
            ConfirmBookingUseCase confirmBookingUseCase,
            CancelBookingUseCase cancelBookingUseCase, CompleteBookingUseCase completeBookingUseCase, MarkBookingNoShowUseCase markBookingNoShowUseCase, RescheduleBookingUseCase rescheduleBookingUseCase, ListBookingReschedulesUseCase listBookingReschedulesUseCase, CreateIdempotentBookingUseCase createIdempotentBookingUseCase, AuthorizeBookingPolicyOverrideUseCase authorizeOverrideUseCase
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
    public ResponseEntity<Booking> create(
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
                .body(result.booking());
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.read')"
    )
    public ResponseEntity<List<Booking>> findAll(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID professionalId,
            @RequestParam(required = false) BookingStatus status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to
    ) {
        List<Booking> bookings = findBookingsUseCase.execute(
                tenantId(jwt),
                customerId,
                professionalId,
                status,
                from,
                to
        );

        return ResponseEntity.ok(bookings);
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.read')"
    )
    public ResponseEntity<Booking> findById(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(
                findBookingsUseCase.findById(
                        tenantId(jwt),
                        id
                )
        );
    }

    @PatchMapping("/{id}/confirm")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<Booking> confirm(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        return ResponseEntity.ok(
                confirmBookingUseCase.execute(
                        tenantId(jwt),
                        id,
                        actorId(jwt)
                )
        );
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<Booking> cancel(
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

        return ResponseEntity.ok(booking);
    }

    @PatchMapping("/{id}/complete")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<Booking> complete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        Booking booking = completeBookingUseCase.execute(
                tenantId(jwt),
                id,
                actorId(jwt)
        );

        return ResponseEntity.ok(booking);
    }

    @PatchMapping("/{id}/no-show")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<Booking> markNoShow(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        Booking booking = markBookingNoShowUseCase.execute(
                tenantId(jwt),
                id,
                actorId(jwt)
        );

        return ResponseEntity.ok(booking);
    }

    @PatchMapping("/{id}/reschedule")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.manage')"
    )
    public ResponseEntity<Booking> reschedule(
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

        return ResponseEntity.ok(updated);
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
