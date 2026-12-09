package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.adapter.in.web.dto.BookingTrendResponse;
import com.spaflow.dashboard.application.port.in.BookingTrendUseCase;
import com.spaflow.dashboard.domain.model.DashboardGranularity;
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
public class BookingTrendController {

    private final BookingTrendUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public BookingTrendController(

            BookingTrendUseCase useCase,

            CurrentTenantProvider currentTenant

    ) {

        this.useCase =
                Objects.requireNonNull(useCase);

        this.currentTenant =
                Objects.requireNonNull(currentTenant);
    }

    @GetMapping("/bookings/trend")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.dashboard.operational.read')"
    )
    public ResponseEntity<BookingTrendResponse> summarize(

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
                    name = "granularity",
                    defaultValue = "DAY"
            )
            DashboardGranularity granularity,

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

        UUID tenantId =
                currentTenant.requireTenantId();

        OperationalDashboardFilter filter =
                new OperationalDashboardFilter(

                        new DashboardPeriod(
                                from,
                                to
                        ),

                        professionalId,

                        serviceId
                );

        var trend = useCase.summarize(

                tenantId,

                filter,

                granularity
        );

        return ResponseEntity.ok()

                .cacheControl(
                        CacheControl.noStore()
                )

                .body(
                        BookingTrendResponse.from(trend)
                );
    }
}
