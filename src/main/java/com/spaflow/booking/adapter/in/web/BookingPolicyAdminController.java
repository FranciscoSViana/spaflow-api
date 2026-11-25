package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.BookingPolicyRequest;
import com.spaflow.booking.application.usecase.ManageBookingPolicyUseCase;
import com.spaflow.booking.domain.model.BookingPolicy;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants/{tenantId}/booking-policy")
public class BookingPolicyAdminController {
    private final ManageBookingPolicyUseCase useCase;

    public BookingPolicyAdminController(ManageBookingPolicyUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping
    @PreAuthorize("@tenantPermissionGuard.canForTenant(authentication, 'tenant.settings.read', #tenantId)")
    public ResponseEntity<BookingPolicy> get(@PathVariable UUID tenantId) {
        return ResponseEntity.ok(useCase.get(tenantId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Configurações do tenant não encontradas")));
    }

    @PutMapping
    @PreAuthorize("@tenantPermissionGuard.canForTenant(authentication, 'tenant.settings.manage', #tenantId)")
    public ResponseEntity<BookingPolicy> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody BookingPolicyRequest request
    ) {
        BookingPolicy policy = request.toDomain();
        if (!useCase.update(tenantId, policy)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, "Configurações do tenant não encontradas");
        }
        return ResponseEntity.ok(policy);
    }
}
