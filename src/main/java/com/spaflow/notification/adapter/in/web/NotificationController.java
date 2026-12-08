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
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;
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

    public NotificationController(
            NotificationQueryUseCase queries
    ) {

        this.queries =
                Objects.requireNonNull(queries);
    }

    @GetMapping
    public ResponseEntity<PageResponse<NotificationResponse>>
    findAll(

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
        ).map(NotificationResponse::from);

        return NotificationWebSupport.ok(
                toResponse(result)
        );
    }

    @GetMapping("/{id}")
    public ResponseEntity<NotificationResponse> get(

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
                NotificationResponse.from(result)
        );
    }

    @GetMapping("/references/{type}/{id}")
    public ResponseEntity<PageResponse<NotificationResponse>>
    findByReference(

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
        ).map(NotificationResponse::from);

        return NotificationWebSupport.ok(
                toResponse(result)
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
