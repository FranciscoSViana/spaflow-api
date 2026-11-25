package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.usecase.FindBookingHistoryUseCase;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/bookings")
public class BookingHistoryController {

    private final FindBookingHistoryUseCase useCase;

    public BookingHistoryController(
            FindBookingHistoryUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping("/{id}/history")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.bookings.read')"
    )
    public ResponseEntity<List<BookingStatusHistory>> findHistory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {
        UUID tenantId = UUID.fromString(
                jwt.getClaimAsString("tenant_id")
        );

        return ResponseEntity.ok(
                useCase.execute(tenantId, id)
        );
    }
}
