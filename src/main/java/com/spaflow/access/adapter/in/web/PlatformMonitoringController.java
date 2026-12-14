package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.PlatformMonitoringUseCase;
import com.spaflow.access.domain.model.PlatformAuditEvent;
import com.spaflow.access.domain.model.PlatformAuditPage;
import com.spaflow.access.domain.model.PlatformAuditQuery;
import com.spaflow.access.domain.model.PlatformTenantSummary;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/platform")
public class PlatformMonitoringController {

    private final PlatformMonitoringUseCase monitoring;

    public PlatformMonitoringController(
            PlatformMonitoringUseCase monitoring
    ) {

        this.monitoring = monitoring;
    }

    @GetMapping("/dashboard/tenants")
    public ResponseEntity<TenantSummaryResponse>
    summarizeTenants(
            Authentication authentication
    ) {

        PlatformTenantSummary summary =
                monitoring.summarizeTenants(authentication);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new TenantSummaryResponse(
                                summary.total(),
                                summary.trial(),
                                summary.active(),
                                summary.suspended(),
                                summary.cancelled()
                        )
                );
    }

    @GetMapping("/audit/events")
    public ResponseEntity<AuditPageResponse>
    findAuditEvents(

            Authentication authentication,

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant from,

            @RequestParam
            @DateTimeFormat(
                    iso = DateTimeFormat.ISO.DATE_TIME
            )
            Instant to,

            @RequestParam(required = false)
            PlatformAuditEvent.Source source,

            @RequestParam(required = false)
            UUID tenantId,

            @RequestParam(required = false)
            UUID actorUserId,

            @RequestParam(required = false)
            String action,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size
    ) {

        PlatformAuditQuery query;

        try {

            query = new PlatformAuditQuery(
                    from,
                    to,
                    source,
                    tenantId,
                    actorUserId,
                    action,
                    page,
                    size
            );

        } catch (IllegalArgumentException exception) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid audit query."
            );
        }

        PlatformAuditPage result =
                monitoring.findAuditEvents(
                        authentication,
                        query
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new AuditPageResponse(
                                result.content()
                                        .stream()
                                        .map(AuditEventResponse::from)
                                        .toList(),
                                result.page(),
                                result.size(),
                                result.totalElements(),
                                result.totalPages()
                        )
                );
    }

    public record TenantSummaryResponse(
            long total,
            long trial,
            long active,
            long suspended,
            long cancelled
    ) {
    }

    public record AuditEventResponse(
            UUID id,
            PlatformAuditEvent.Source source,
            UUID actorUserId,
            UUID targetUserId,
            UUID tenantId,
            String action,
            String outcome,
            Instant createdAt
    ) {

        public static AuditEventResponse from(
                PlatformAuditEvent event
        ) {

            return new AuditEventResponse(
                    event.id(),
                    event.source(),
                    event.actorUserId(),
                    event.targetUserId(),
                    event.tenantId(),
                    event.action(),
                    event.outcome(),
                    event.createdAt()
            );
        }
    }

    public record AuditPageResponse(
            List<AuditEventResponse> content,
            int page,
            int size,
            long totalElements,
            long totalPages
    ) {
    }
}
