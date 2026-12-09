package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.adapter.in.web.dto.ReceivablesDashboardResponse;
import com.spaflow.dashboard.application.port.in.ReceivablesDashboardUseCase;
import com.spaflow.shared.security.CurrentTenantProvider;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

@RestController
@RequestMapping("/api/v1/dashboard")
public class ReceivablesDashboardController {

    private final ReceivablesDashboardUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public ReceivablesDashboardController(

            ReceivablesDashboardUseCase useCase,

            CurrentTenantProvider currentTenant

    ) {

        this.useCase =
                Objects.requireNonNull(useCase);

        this.currentTenant =
                Objects.requireNonNull(currentTenant);
    }

    @GetMapping("/financial/receivables")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.dashboard.financial.read')"
    )
    public ResponseEntity<ReceivablesDashboardResponse>
    summarize() {

        var dashboard = useCase.summarize(
                currentTenant.requireTenantId()
        );

        return ResponseEntity.ok()

                .cacheControl(CacheControl.noStore())

                .body(
                        ReceivablesDashboardResponse.from(
                                dashboard
                        )
                );
    }
}
