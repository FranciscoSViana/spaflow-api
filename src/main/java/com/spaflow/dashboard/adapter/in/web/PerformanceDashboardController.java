package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.adapter.in.web.dto.BookingDemandResponse;
import com.spaflow.dashboard.adapter.in.web.dto.CustomerPerformanceResponse;
import com.spaflow.dashboard.adapter.in.web.dto.PerformanceDashboardResponse;
import com.spaflow.dashboard.application.port.in.PerformanceDashboardUseCase;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.OperationalDashboardFilter;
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
@RequestMapping("/api/v1/dashboard")
@PreAuthorize(
        "@tenantPermissionGuard.can("
                + "authentication, "
                + "'tenant.dashboard.performance.read')"
)
public class PerformanceDashboardController {

    private final PerformanceDashboardUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public PerformanceDashboardController(

            PerformanceDashboardUseCase useCase,

            CurrentTenantProvider currentTenant

    ) {

        this.useCase =
                Objects.requireNonNull(useCase);

        this.currentTenant =
                Objects.requireNonNull(currentTenant);
    }

    @GetMapping("/services/performance")
    public ResponseEntity<PerformanceDashboardResponse>
    summarizeServices(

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
                    name = "professionalId",
                    required = false
            )
            UUID professionalId,

            @RequestParam(
                    name = "serviceId",
                    required = false
            )
            UUID serviceId

    ) {

        var dashboard = useCase.summarizeServices(

                currentTenant.requireTenantId(),

                filter(
                        from,
                        to,
                        professionalId,
                        serviceId
                )
        );

        return noStore(
                PerformanceDashboardResponse.from(dashboard)
        );
    }

    @GetMapping("/professionals/performance")
    public ResponseEntity<PerformanceDashboardResponse>
    summarizeProfessionals(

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
                    name = "professionalId",
                    required = false
            )
            UUID professionalId,

            @RequestParam(
                    name = "serviceId",
                    required = false
            )
            UUID serviceId

    ) {

        var dashboard = useCase.summarizeProfessionals(

                currentTenant.requireTenantId(),

                filter(
                        from,
                        to,
                        professionalId,
                        serviceId
                )
        );

        return noStore(
                PerformanceDashboardResponse.from(dashboard)
        );
    }

    @GetMapping("/customers/summary")
    public ResponseEntity<CustomerPerformanceResponse>
    summarizeCustomers(

            @RequestParam("from")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE
            )
            LocalDate to

    ) {

        var dashboard = useCase.summarizeCustomers(

                currentTenant.requireTenantId(),

                new DashboardPeriod(from, to)
        );

        return noStore(
                CustomerPerformanceResponse.from(dashboard)
        );
    }

    @GetMapping("/bookings/demand")
    public ResponseEntity<BookingDemandResponse>
    summarizeDemand(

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
                    name = "professionalId",
                    required = false
            )
            UUID professionalId,

            @RequestParam(
                    name = "serviceId",
                    required = false
            )
            UUID serviceId

    ) {

        var dashboard = useCase.summarizeDemand(

                currentTenant.requireTenantId(),

                filter(
                        from,
                        to,
                        professionalId,
                        serviceId
                )
        );

        return noStore(
                BookingDemandResponse.from(dashboard)
        );
    }

    private OperationalDashboardFilter filter(

            LocalDate from,

            LocalDate to,

            UUID professionalId,

            UUID serviceId

    ) {

        return new OperationalDashboardFilter(

                new DashboardPeriod(from, to),

                professionalId,

                serviceId
        );
    }

    private <T> ResponseEntity<T> noStore(T response) {

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(response);
    }
}
