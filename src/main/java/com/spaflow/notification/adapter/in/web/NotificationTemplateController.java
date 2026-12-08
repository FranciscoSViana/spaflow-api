package com.spaflow.notification.adapter.in.web;

import com.spaflow.notification.adapter.in.web.dto.NotificationRequests.CreateTemplateRequest;
import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.PageResponse;
import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.TemplateResponse;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.service.NotificationAdministrationService;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications/templates")
public class NotificationTemplateController {

    private final NotificationTemplateUseCase templates;

    private final NotificationAdministrationService administration;

    public NotificationTemplateController(
            NotificationTemplateUseCase templates,
            NotificationAdministrationService administration
    ) {

        this.templates =
                Objects.requireNonNull(templates);

        this.administration =
                Objects.requireNonNull(administration);
    }

    @PostMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.templates.manage')"
    )
    public ResponseEntity<TemplateResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateTemplateRequest request
    ) {

        var command =
                new NotificationTemplateUseCase.CreateTemplateCommand(
                        NotificationWebSupport.tenantId(jwt),
                        request.eventType(),
                        request.channel(),
                        request.subject(),
                        request.body()
                );

        var result = administration.createTemplate(
                NotificationWebSupport.actorId(jwt),
                command
        );

        return NotificationWebSupport.created(
                TemplateResponse.from(result)
        );
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.templates.read')"
    )
    public ResponseEntity<PageResponse<TemplateResponse>> findVersions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam NotificationEventType eventType,
            @RequestParam NotificationChannel channel,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        var result = templates.findVersions(
                NotificationWebSupport.tenantId(jwt),
                eventType,
                channel,
                page,
                size
        ).map(TemplateResponse::from);

        return NotificationWebSupport.ok(
                new PageResponse<>(
                        result.content(),
                        result.page(),
                        result.size(),
                        result.hasNext()
                )
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.templates.read')"
    )
    public ResponseEntity<TemplateResponse> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        var result = templates.get(
                NotificationWebSupport.tenantId(jwt),
                id
        );

        return NotificationWebSupport.ok(
                TemplateResponse.from(result)
        );
    }

    @PatchMapping("/{id}/activate")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.templates.manage')"
    )
    public ResponseEntity<TemplateResponse> activate(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        var result = administration.activateTemplate(
                NotificationWebSupport.tenantId(jwt),
                NotificationWebSupport.actorId(jwt),
                id
        );

        return NotificationWebSupport.ok(
                TemplateResponse.from(result)
        );
    }

    @PatchMapping("/{id}/deactivate")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.templates.manage')"
    )
    public ResponseEntity<TemplateResponse> deactivate(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        var result = administration.deactivateTemplate(
                NotificationWebSupport.tenantId(jwt),
                NotificationWebSupport.actorId(jwt),
                id
        );

        return NotificationWebSupport.ok(
                TemplateResponse.from(result)
        );
    }
}
