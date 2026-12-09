package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.adapter.in.web.dto.RevenuePerformanceResponse;
import com.spaflow.dashboard.application.port.in.RevenuePerformanceUseCase;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.RevenueDimension;
import com.spaflow.shared.security.CurrentTenantProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/dashboard/financial")
public class RevenuePerformanceController {

    private final RevenuePerformanceUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public RevenuePerformanceController(

            RevenuePerformanceUseCase useCase,

            CurrentTenantProvider currentTenant

    ) {

        this.useCase =
                Objects.requireNonNull(useCase);

        this.currentTenant =
                Objects.requireNonNull(currentTenant);
    }

    @GetMapping("/services")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.dashboard.financial.read')"
    )
    public ResponseEntity<RevenuePerformanceResponse>
    services(

            @RequestParam("from")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate to,

            @RequestParam(
                    value = "professionalId",
                    required = false
            )
            UUID professionalId,

            @RequestParam(
                    value = "serviceId",
                    required = false
            )
            UUID serviceId

    ) {

        return summarize(

                from,

                to,

                RevenueDimension.SERVICE,

                professionalId,

                serviceId
        );
    }

    @GetMapping("/professionals")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.dashboard.financial.read')"
    )
    public ResponseEntity<RevenuePerformanceResponse>
    professionals(

            @RequestParam("from")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate to,

            @RequestParam(
                    value = "professionalId",
                    required = false
            )
            UUID professionalId,

            @RequestParam(
                    value = "serviceId",
                    required = false
            )
            UUID serviceId

    ) {

        return summarize(

                from,

                to,

                RevenueDimension.PROFESSIONAL,

                professionalId,

                serviceId
        );
    }

    private ResponseEntity<RevenuePerformanceResponse>
    summarize(

            LocalDate from,

            LocalDate to,

            RevenueDimension dimension,

            UUID professionalId,

            UUID serviceId

    ) {

        UUID tenantId =
                currentTenant.requireTenantId();

        var dashboard = useCase.summarize(

                tenantId,

                new DashboardPeriod(from, to),

                dimension,

                professionalId,

                serviceId
        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(
                        RevenuePerformanceResponse.from(
                                dashboard
                        )
                );
    }
}
