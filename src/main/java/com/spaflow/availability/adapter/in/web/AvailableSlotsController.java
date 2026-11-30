package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@Validated
@RequestMapping("/api/v1/availability")
public class AvailableSlotsController {

    private final FindAvailableSlotsUseCase useCase;

    public AvailableSlotsController(
            FindAvailableSlotsUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping("/slots")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.availability.read')"
    )
    public List<AvailableSlot> slots(
            @AuthenticationPrincipal Jwt jwt,

            @RequestParam
            @NotNull
            UUID professionalId,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @NotNull
            LocalDate date,

            @RequestParam
            @Min(ServiceDurationPolicy.MIN_DURATION_MINUTES)
            @Max(ServiceDurationPolicy.MAX_DURATION_MINUTES)
            int durationMinutes,

            @RequestParam(defaultValue = "0")
            @Min(ServiceDurationPolicy.MIN_BUFFER_MINUTES)
            @Max(ServiceDurationPolicy.MAX_BUFFER_MINUTES)
            int bufferBeforeMinutes,

            @RequestParam(defaultValue = "0")
            @Min(ServiceDurationPolicy.MIN_BUFFER_MINUTES)
            @Max(ServiceDurationPolicy.MAX_BUFFER_MINUTES)
            int bufferAfterMinutes,

            @RequestParam(
                    defaultValue = ""
                            + ServiceDurationPolicy.DEFAULT_SLOT_STEP_MINUTES
            )
            @Min(ServiceDurationPolicy.MIN_SLOT_STEP_MINUTES)
            @Max(ServiceDurationPolicy.MAX_SLOT_STEP_MINUTES)
            int stepMinutes
    ) {

        UUID tenantId = UUID.fromString(
                jwt.getClaimAsString("tenant_id")
        );

        return useCase.execute(
                tenantId,
                professionalId,
                date,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                stepMinutes
        );
    }
}
