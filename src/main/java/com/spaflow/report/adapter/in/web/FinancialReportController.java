package com.spaflow.report.adapter.in.web;

import com.spaflow.report.application.port.in.ReportUseCase;
import com.spaflow.report.domain.model.*;
import com.spaflow.shared.security.CurrentTenantProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

@RestController
@RequestMapping("/api/v1/reports/financial")
@PreAuthorize(
        "@tenantPermissionGuard.can(authentication, "
                + "'tenant.reports.financial.read')"
)
public class FinancialReportController {

    private final ReportUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public FinancialReportController(
            ReportUseCase useCase,
            CurrentTenantProvider currentTenant
    ) {

        this.useCase = useCase;

        this.currentTenant = currentTenant;
    }

    @GetMapping
    public ResponseEntity<ReportPage<FinancialReportItem>> list(

            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,

            @RequestParam(value = "movementType", required = false)
            FinancialMovementType movementType,

            @RequestParam(value = "paymentMethod", required = false)
            String paymentMethod,

            @RequestParam(value = "page", defaultValue = "0")
            int page,

            @RequestParam(value = "size", defaultValue = "50")
            int size

    ) {

        var result = useCase.financial(
                currentTenant.requireTenantId(),
                filter(from, to, movementType, paymentMethod),
                new ReportPagination(page, size)
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(result);
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(

            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,

            @RequestParam(value = "movementType", required = false)
            FinancialMovementType movementType,

            @RequestParam(value = "paymentMethod", required = false)
            String paymentMethod

    ) {

        byte[] content = useCase.exportFinancial(
                currentTenant.requireTenantId(),
                filter(from, to, movementType, paymentMethod)
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(
                        MediaType.parseMediaType(
                                "text/csv;charset=UTF-8"
                        )
                )
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"financial-report.csv\""
                )
                .contentLength(content.length)
                .body(content);
    }

    private FinancialReportFilter filter(
            LocalDate from,
            LocalDate to,
            FinancialMovementType movementType,
            String paymentMethod
    ) {

        return new FinancialReportFilter(
                new ReportPeriod(from, to),
                movementType,
                paymentMethod
        );
    }
}
