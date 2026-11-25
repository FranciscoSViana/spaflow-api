package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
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
            @Min(5)
            @Max(480)
            int durationMinutes,

            @RequestParam(defaultValue = "0")
            @Min(0)
            @Max(240)
            int bufferBeforeMinutes,

            @RequestParam(defaultValue = "0")
            @Min(0)
            @Max(240)
            int bufferAfterMinutes,

            @RequestParam(defaultValue = "15")
            @Min(5)
            @Max(120)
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
