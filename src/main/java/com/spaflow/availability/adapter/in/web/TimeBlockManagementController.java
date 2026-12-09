package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.TimeBlockManagementService;
import com.spaflow.availability.domain.model.TimeBlock;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/availability/blocks")
public class TimeBlockManagementController {

    private final TimeBlockManagementService service;

    public TimeBlockManagementController(
            TimeBlockManagementService service
    ) {
        this.service = service;
    }

    public record UpdateBlockRequest(

            @NotNull
            Instant start,

            @NotNull
            Instant end,

            @Size(max = 255)
            String reason
    ) {
    }

    @GetMapping("/{blockId}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.availability.read')"
    )
    public ResponseEntity<TimeBlock> find(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID blockId
    ) {

        return ResponseEntity.ok(
                service.find(
                        tenantId(jwt),
                        blockId
                )
        );
    }

    @PutMapping("/{blockId}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.availability.manage')"
    )
    public ResponseEntity<TimeBlock> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID blockId,
            @Valid @RequestBody UpdateBlockRequest request
    ) {

        return ResponseEntity.ok(
                service.update(
                        tenantId(jwt),
                        blockId,
                        request.start(),
                        request.end(),
                        request.reason()
                )
        );
    }

    @DeleteMapping("/{blockId}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, 'tenant.availability.manage')"
    )
    public ResponseEntity<Void> cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID blockId
    ) {

        service.cancel(
                tenantId(jwt),
                blockId,
                UUID.fromString(jwt.getSubject())
        );

        return ResponseEntity.noContent().build();
    }

    private UUID tenantId(Jwt jwt) {

        return UUID.fromString(
                jwt.getClaimAsString("tenant_id")
        );
    }
}
