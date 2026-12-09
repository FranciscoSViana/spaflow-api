package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.adapter.in.web.dto.PaymentMethodsDashboardResponse;
import com.spaflow.dashboard.application.port.in.PaymentMethodsDashboardUseCase;
import com.spaflow.dashboard.domain.model.DashboardPeriod;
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

@RestController
@RequestMapping("/api/v1/dashboard")
public class PaymentMethodsDashboardController {

    private final PaymentMethodsDashboardUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public PaymentMethodsDashboardController(

            PaymentMethodsDashboardUseCase useCase,

            CurrentTenantProvider currentTenant

    ) {

        this.useCase =
                Objects.requireNonNull(useCase);

        this.currentTenant =
                Objects.requireNonNull(currentTenant);
    }

    @GetMapping("/financial/payment-methods")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.dashboard.financial.read')"
    )
    public ResponseEntity<PaymentMethodsDashboardResponse>
    summarize(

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

        var dashboard = useCase.summarize(

                currentTenant.requireTenantId(),

                new DashboardPeriod(from, to)
        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(
                        PaymentMethodsDashboardResponse.from(
                                dashboard
                        )
                );
    }
}
