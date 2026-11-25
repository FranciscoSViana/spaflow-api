package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/availability")
public class AvailabilityController {

    private final AvailabilityApplicationService service;

    public AvailabilityController(
            AvailabilityApplicationService service
    ) {
        this.service = service;
    }

    public record HoursRequest(
            UUID professionalId,
            @NotNull DayOfWeek dayOfWeek,
            @NotNull LocalTime start,
            @NotNull LocalTime end
    ) {
    }

    public record BlockRequest(
            UUID professionalId,
            @NotNull Instant start,
            @NotNull Instant end,
            String reason
    ) {
    }

    @PostMapping("/weekly-hours")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.availability.manage')"
    )
    public ResponseEntity<WeeklyHours> addHours(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody HoursRequest request
    ) {

        WeeklyHours created = service.addHours(
                tenantId(jwt),
                request.professionalId(),
                request.dayOfWeek(),
                request.start(),
                request.end()
        );

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(created);
    }

    @GetMapping("/weekly-hours")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.availability.read')"
    )
    public List<WeeklyHours> hours(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID professionalId,
            @RequestParam DayOfWeek dayOfWeek
    ) {

        return service.hours(
                tenantId(jwt),
                professionalId,
                dayOfWeek
        );
    }

    @PostMapping("/blocks")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.availability.manage')"
    )
    public ResponseEntity<TimeBlock> addBlock(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody BlockRequest request
    ) {

        TimeBlock created = service.addBlock(
                tenantId(jwt),
                request.professionalId(),
                request.start(),
                request.end(),
                request.reason()
        );

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(created);
    }

    @GetMapping("/blocks")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.availability.read')"
    )
    public List<TimeBlock> blocks(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID professionalId,
            @RequestParam Instant from,
            @RequestParam Instant to
    ) {

        return service.blocks(
                tenantId(jwt),
                professionalId,
                from,
                to
        );
    }

    private UUID tenantId(Jwt jwt) {

        return UUID.fromString(
                jwt.getClaimAsString("tenant_id")
        );
    }
}
