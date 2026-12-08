package com.spaflow.notification.adapter.in.web;

import com.spaflow.notification.adapter.in.web.dto.NotificationRequests.SavePreferenceRequest;
import com.spaflow.notification.adapter.in.web.dto.NotificationResponses.PreferenceResponse;
import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.service.NotificationAdministrationService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications/preferences")
public class NotificationPreferenceController {

    private final NotificationPreferenceUseCase preferences;

    private final NotificationAdministrationService administration;

    public NotificationPreferenceController(
            NotificationPreferenceUseCase preferences,
            NotificationAdministrationService administration
    ) {

        this.preferences =
                Objects.requireNonNull(preferences);

        this.administration =
                Objects.requireNonNull(administration);
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.preferences.read')"
    )
    public ResponseEntity<List<PreferenceResponse>> findAll(
            @AuthenticationPrincipal Jwt jwt
    ) {

        UUID tenantId =
                NotificationWebSupport.tenantId(jwt);

        var result = preferences.findAll(tenantId)
                .stream()
                .map(PreferenceResponse::from)
                .toList();

        return NotificationWebSupport.ok(result);
    }

    @GetMapping("/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.preferences.read')"
    )
    public ResponseEntity<PreferenceResponse> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        var result = preferences.get(
                NotificationWebSupport.tenantId(jwt),
                id
        );

        return NotificationWebSupport.ok(
                PreferenceResponse.from(result)
        );
    }

    @PutMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can("
                    + "authentication, "
                    + "'tenant.notification.preferences.manage')"
    )
    public ResponseEntity<PreferenceResponse> save(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody SavePreferenceRequest request
    ) {

        var command =
                new NotificationPreferenceUseCase.SavePreferenceCommand(
                        NotificationWebSupport.tenantId(jwt),
                        request.eventType(),
                        request.channel(),
                        request.enabled(),
                        request.reminderOffsetMinutes(),
                        request.expectedVersion()
                );

        var result = administration.savePreference(
                NotificationWebSupport.actorId(jwt),
                command
        );

        return NotificationWebSupport.ok(
                PreferenceResponse.from(result)
        );
    }
}
