package com.spaflow.notification.adapter.in.web;

import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.AttemptResponse;
import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.NotificationResponse;
import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.PageResponse;
import com.spaflow.notification.application.model.NotificationPage;
import com.spaflow.notification.application.port.in.NotificationQueryUseCase;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReferenceType;
import com.spaflow.notification.domain.model.NotificationStatus;
import com.spaflow.notification.domain.model.NotificationSummary;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.security.TenantPermissionGuard;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize(
        "@tenantPermissionGuard.can("
                + "authentication, "
                + "'tenant.notification.outbox.read')"
)
public class NotificationController {

    private final NotificationQueryUseCase queries;
    private final BusinessRecordNumberQueryPort numbers;
    private final TenantPermissionGuard guard;

    public NotificationController(
            NotificationQueryUseCase queries,
            BusinessRecordNumberQueryPort numbers,
            TenantPermissionGuard guard
    ) {
        this.queries = Objects.requireNonNull(queries);
        this.numbers = Objects.requireNonNull(numbers);
        this.guard = Objects.requireNonNull(guard);
    }

    @GetMapping
    public ResponseEntity<PageResponse<NotificationResponse>>
    findAll(
            Authentication authentication,

            @AuthenticationPrincipal
            Jwt jwt,

            @RequestParam(required = false)
            NotificationEventType eventType,

            @RequestParam(required = false)
            NotificationChannel channel,

            @RequestParam(required = false)
            NotificationStatus status,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        validatePagination(page, size);

        var result = queries.findAll(
                NotificationWebSupport.tenantId(jwt),
                eventType,
                channel,
                status,
                page,
                size
        );
        var mapped = enrich(authentication, NotificationWebSupport.tenantId(jwt), result);

        return NotificationWebSupport.ok(
                toResponse(mapped)
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<NotificationResponse> get(
            Authentication authentication,

            @AuthenticationPrincipal
            Jwt jwt,

            @PathVariable
            UUID id

    ) {

        var result = queries.get(
                NotificationWebSupport.tenantId(jwt),
                id
        );

        return NotificationWebSupport.ok(
                responses(authentication, NotificationWebSupport.tenantId(jwt), List.of(result)).getFirst()
        );
    }

    @GetMapping("/references/{type}/{id}")
    public ResponseEntity<PageResponse<NotificationResponse>>
    findByReference(
            Authentication authentication,

            @AuthenticationPrincipal
            Jwt jwt,

            @PathVariable
            NotificationReferenceType type,

            @PathVariable
            UUID id,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        validatePagination(page, size);

        var result = queries.findByReference(
                NotificationWebSupport.tenantId(jwt),
                type,
                id,
                page,
                size
        );
        var mapped = enrich(authentication, NotificationWebSupport.tenantId(jwt), result);

        return NotificationWebSupport.ok(
                toResponse(mapped)
        );
    }

    @GetMapping("/{id}/attempts")
    public ResponseEntity<PageResponse<AttemptResponse>>
    findAttempts(

            @AuthenticationPrincipal
            Jwt jwt,

            @PathVariable
            UUID id,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size

    ) {

        validatePagination(page, size);

        var result = queries.findAttempts(
                NotificationWebSupport.tenantId(jwt),
                id,
                page,
                size
        ).map(AttemptResponse::from);

        return NotificationWebSupport.ok(
                toResponse(result)
        );
    }

    private NotificationPage<NotificationResponse> enrich(Authentication authentication,
            UUID tenantId, NotificationPage<NotificationSummary> page) {
        return new NotificationPage<>(responses(authentication, tenantId, page.content()),
                page.page(), page.size(), page.hasNext());
    }

    private List<NotificationResponse> responses(Authentication authentication,
            UUID tenantId, List<NotificationSummary> summaries) {
        if (summaries.stream().anyMatch(summary -> !tenantId.equals(summary.tenantId()))) {
            throw new IllegalStateException("Invalid notification scope");
        }
        Map<NotificationReferenceType, Map<UUID, String>> projected =
                new EnumMap<>(NotificationReferenceType.class);
        for (NotificationReferenceType type : NotificationReferenceType.values()) {
            var ids = summaries.stream().filter(summary -> summary.reference().type() == type)
                    .map(summary -> summary.reference().id()).distinct().toList();
            if (ids.isEmpty()) continue;
            String permission = type == NotificationReferenceType.BOOKING
                    ? "tenant.bookings.read" : "tenant.finance.read";
            if (!guard.canForTenant(authentication, permission, tenantId)) continue;
            TenantRecordType recordType = switch (type) {
                case BOOKING -> TenantRecordType.BOOKING;
                case PAYMENT -> TenantRecordType.FINANCIAL_PAYMENT;
                case REFUND -> TenantRecordType.FINANCIAL_REFUND;
            };
            projected.put(type, numbers.tenantNumbers(recordType, tenantId, ids));
        }
        return summaries.stream().map(summary -> NotificationResponse.from(summary,
                projected.getOrDefault(summary.reference().type(), Map.of())
                        .get(summary.reference().id()))).toList();
    }

    private static <T> PageResponse<T> toResponse(
            NotificationPage<T> page
    ) {

        return new PageResponse<>(
                page.content(),
                page.page(),
                page.size(),
                page.hasNext()
        );
    }

    private static void validatePagination(
            int page,
            int size
    ) {

        if (page < 0
                || size < 1
                || size > 100
                || (long) page * size > 100000) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Paginação inválida."
            );
        }
    }
}
