package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class TenantRegistrationManagementController {

    private static final String OWNER_AUTHORIZATION =
            "@platformAuthorization.isAdministrator(authentication)";

    private final TenantRegistrationManagementUseCase service;
    private final RateLimitService rateLimit;
    private final ClientIpResolver clientIp;

    public TenantRegistrationManagementController(
            TenantRegistrationManagementUseCase service,
            RateLimitService rateLimit,
            ClientIpResolver clientIp
    ) {

        this.service = service;
        this.rateLimit = rateLimit;
        this.clientIp = clientIp;
    }

    @GetMapping("/platform/registrations")
    @PreAuthorize(OWNER_AUTHORIZATION)
    public ResponseEntity<TenantRegistrationManagementUseCase.Page> list(
            @RequestParam(required = false)
            TenantRegistrationStatus status,

            @RequestParam(defaultValue = "0") int page,

            @RequestParam(defaultValue = "20") int size
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.list(status, page, size));
    }

    @GetMapping("/platform/registrations/{id}")
    @PreAuthorize(OWNER_AUTHORIZATION)
    public ResponseEntity<TenantRegistrationManagementUseCase.Registration> find(
            @PathVariable UUID id
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.find(id));
    }

    @PostMapping("/platform/registrations/{id}/approve")
    @PreAuthorize(OWNER_AUTHORIZATION)
    public ResponseEntity<TenantRegistrationManagementUseCase.Registration> approve(
            @PathVariable UUID id
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.approve(id));
    }

    @PostMapping("/platform/registrations/{id}/reject")
    @PreAuthorize(OWNER_AUTHORIZATION)
    public ResponseEntity<TenantRegistrationManagementUseCase.Registration> reject(
            @PathVariable UUID id,
            @Valid @RequestBody RejectRequest request
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.reject(id, request.reason()));
    }

    @PostMapping("/platform/registrations/{id}/resend-invitation")
    @PreAuthorize(OWNER_AUTHORIZATION)
    public ResponseEntity<Void> resendInvitation(
            @PathVariable UUID id
    ) {

        service.resendInvitation(id);

        return ResponseEntity.accepted().build();
    }

    @PostMapping("/onboarding/establishments/activate-owner")
    public ResponseEntity<Void> activateOwner(
            @Valid @RequestBody ActivateOwnerRequest request,
            HttpServletRequest servletRequest
    ) {

        rateLimit.enforce(
                "ONBOARDING_ACTIVATE_IP",
                clientIp.resolve(servletRequest)
        );

        rateLimit.enforce(
                "ONBOARDING_ACTIVATE_REGISTRATION",
                request.registrationId().toString()
        );

        rateLimit.enforce(
                "ONBOARDING_ACTIVATE_GLOBAL",
                "GLOBAL"
        );

        service.activateOwner(
                request.registrationId(),
                request.token(),
                request.password()
        );

        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(
            TenantRegistrationManagementUseCase.ManagementException.class
    )
    public ResponseEntity<ProblemDetail> handleManagementException(
            TenantRegistrationManagementUseCase.ManagementException exception
    ) {

        HttpStatus status = switch (exception.reason()) {

            case NOT_FOUND -> HttpStatus.NOT_FOUND;

            case INVALID_STATE,
                 INVITATION_UNAVAILABLE -> HttpStatus.CONFLICT;

            case INVALID_ACTIVATION -> HttpStatus.BAD_REQUEST;
        };

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(
                        status,
                        exception.getMessage()
                ));
    }

    public record RejectRequest(

            @NotBlank
            @Size(max = 1000)
            String reason

    ) {
    }

    public record ActivateOwnerRequest(

            @NotNull
            UUID registrationId,

            @NotBlank
            @Pattern(regexp = "[A-Za-z0-9_-]{43}")
            String token,

            @NotBlank
            @Size(max = 256)
            String password

    ) {

        @Override
        public String toString() {
            return "ActivateOwnerRequest[credentials=REDACTED]";
        }
    }
}
