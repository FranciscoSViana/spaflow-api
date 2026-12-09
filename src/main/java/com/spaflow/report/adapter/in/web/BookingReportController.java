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
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/reports/bookings")
@PreAuthorize(
        "@tenantPermissionGuard.can(authentication, "
                + "'tenant.reports.operational.read')"
)
public class BookingReportController {

    private final ReportUseCase useCase;

    private final CurrentTenantProvider currentTenant;

    public BookingReportController(
            ReportUseCase useCase,
            CurrentTenantProvider currentTenant
    ) {

        this.useCase = useCase;

        this.currentTenant = currentTenant;
    }

    @GetMapping
    public ResponseEntity<ReportPage<BookingReportItem>> list(

            @RequestParam("from")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam("to")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,

            @RequestParam(value = "serviceId", required = false)
            UUID serviceId,

            @RequestParam(value = "professionalId", required = false)
            UUID professionalId,

            @RequestParam(value = "customerId", required = false)
            UUID customerId,

            @RequestParam(value = "status", required = false)
            BookingReportStatus status,

            @RequestParam(value = "page", defaultValue = "0")
            int page,

            @RequestParam(value = "size", defaultValue = "50")
            int size

    ) {

        var result = useCase.bookings(
                currentTenant.requireTenantId(),
                filter(
                        from,
                        to,
                        serviceId,
                        professionalId,
                        customerId,
                        status
                ),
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

            @RequestParam(value = "serviceId", required = false)
            UUID serviceId,

            @RequestParam(value = "professionalId", required = false)
            UUID professionalId,

            @RequestParam(value = "customerId", required = false)
            UUID customerId,

            @RequestParam(value = "status", required = false)
            BookingReportStatus status

    ) {

        byte[] content = useCase.exportBookings(
                currentTenant.requireTenantId(),
                filter(
                        from,
                        to,
                        serviceId,
                        professionalId,
                        customerId,
                        status
                )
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
                        "attachment; filename=\"bookings-report.csv\""
                )
                .contentLength(content.length)
                .body(content);
    }

    private BookingReportFilter filter(
            LocalDate from,
            LocalDate to,
            UUID serviceId,
            UUID professionalId,
            UUID customerId,
            BookingReportStatus status
    ) {

        return new BookingReportFilter(
                new ReportPeriod(from, to),
                serviceId,
                professionalId,
                customerId,
                status
        );
    }
}
