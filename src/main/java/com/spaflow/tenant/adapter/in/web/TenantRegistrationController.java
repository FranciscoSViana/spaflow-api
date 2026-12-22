package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.adapter.in.web.dto.TenantRegistrationRequest;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping(
        path = "/api/v1/onboarding/establishments"
)
@Tag(
        name = "Cadastro de estabelecimentos",
        description = "Solicitacoes publicas de ingresso no SpaFlow."
)
public class TenantRegistrationController {

    private final TenantRegistrationUseCase useCase;

    private final RateLimitService rateLimit;

    private final ClientIpResolver clientIpResolver;

    public TenantRegistrationController(
            TenantRegistrationUseCase useCase,
            RateLimitService rateLimit,
            ClientIpResolver clientIpResolver
    ) {

        this.useCase = useCase;

        this.rateLimit = rateLimit;

        this.clientIpResolver =
                clientIpResolver;
    }

    @GetMapping(
            path = "/availability",
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    @Operation(
            summary = "Consultar disponibilidade das inscricoes"
    )
    public ResponseEntity<TenantRegistrationUseCase.RegistrationAvailability>
    availability() {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(useCase.availability());
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Solicitar cadastro de estabelecimento"
    )
    public ResponseEntity<RegistrationResponse> register(

            @RequestHeader("Idempotency-Key")
            UUID idempotencyKey,

            @Valid
            @RequestBody
            TenantRegistrationRequest request,

            HttpServletRequest servletRequest

    ) {

        rateLimit.enforce(
                "ONBOARDING_REGISTER_IP",
                clientIpResolver.resolve(servletRequest)
        );

        TenantRegistrationData data =
                request.toData();

        enforceEmailLimits(
                data.ownerEmail()
        );

        var result =
                useCase.register(
                        idempotencyKey,
                        data,
                        request.termsAccepted()
                );

        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .header(
                        "Idempotency-Replayed",
                        Boolean.toString(result.replayed())
                )
                .body(
                        new RegistrationResponse(
                                result.registrationId()
                        )
                );
    }

    @PostMapping(path = "/verify-email", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Confirmar o e-mail da solicitacao"
    )
    public ResponseEntity<Void> verifyEmail(

            @Valid
            @RequestBody
            VerifyEmailRequest request,

            HttpServletRequest servletRequest

    ) {

        rateLimit.enforce(
                "ONBOARDING_VERIFY_IP",
                clientIpResolver.resolve(servletRequest)
        );

        if (!useCase.verifyEmail(request.token())) {

            return ResponseEntity.badRequest()
                    .cacheControl(CacheControl.noStore())
                    .build();
        }

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @PostMapping(path = "/resend-verification", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Reenviar verificacao de e-mail"
    )
    public ResponseEntity<Void> resendVerification(

            @Valid
            @RequestBody
            ResendVerificationRequest request,

            HttpServletRequest servletRequest

    ) {

        rateLimit.enforce(
                "ONBOARDING_RESEND_IP",
                clientIpResolver.resolve(servletRequest)
        );

        String ownerEmail =
                TenantRegistrationData.normalizeEmail(
                        request.ownerEmail()
                );

        enforceEmailLimits(ownerEmail);

        useCase.resendVerification(
                request.registrationId(),
                ownerEmail
        );

        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private void enforceEmailLimits(
            String normalizedEmail
    ) {

        rateLimit.enforce(
                "ONBOARDING_SEND_EMAIL",
                normalizedEmail
        );

        rateLimit.enforce(
                "ONBOARDING_SEND_GLOBAL",
                "PLATFORM"
        );
    }

    @ExceptionHandler(
            TenantRegistrationUseCase
                    .IdempotencyConflictException.class
    )
    public ResponseEntity<Void> handleIdempotencyConflict() {

        return ResponseEntity.status(
                        HttpStatus.CONFLICT
                )
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @ExceptionHandler(
            TenantRegistrationUseCase
                    .RegistrationClosedException.class
    )
    public ResponseEntity<Void> handleRegistrationClosed() {

        return ResponseEntity.status(
                        HttpStatus.SERVICE_UNAVAILABLE
                )
                .cacheControl(CacheControl.noStore())
                .build();
    }

    public record RegistrationResponse(
            UUID registrationId
    ) {
    }

    public record VerifyEmailRequest(

            @NotBlank
            @Pattern(
                    regexp = "^[A-Za-z0-9_-]{43}$"
            )
            String token

    ) {

        @Override
        public String toString() {

            return "VerifyEmailRequest[REDACTED]";
        }
    }

    public record ResendVerificationRequest(

            @NotNull
            UUID registrationId,

            @NotBlank
            @Email
            @Size(max = 254)
            String ownerEmail

    ) {

        @Override
        public String toString() {

            return "ResendVerificationRequest[REDACTED]";
        }
    }
}
