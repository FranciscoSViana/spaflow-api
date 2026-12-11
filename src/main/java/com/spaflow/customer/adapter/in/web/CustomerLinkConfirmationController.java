package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.ConfirmCustomerLinkRequestUseCase;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/link-requests")
@PreAuthorize("@customerAuthorization.canAccess(authentication)")
public class CustomerLinkConfirmationController {

    private final ConfirmCustomerLinkRequestUseCase confirmations;

    public CustomerLinkConfirmationController(
            ConfirmCustomerLinkRequestUseCase confirmations
    ) {
        this.confirmations = confirmations;
    }

    @PostMapping("/{requestId}/confirm")
    public ResponseEntity<ConfirmationResponse> confirm(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID requestId
    ) {

        if (jwt == null) {
            throw new InvalidCustomerLinkAuthorizationException();
        }

        var link = confirmations.confirm(
                UUID.fromString(jwt.getSubject()),
                requestId
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new ConfirmationResponse(
                                link.id(),
                                link.tenantId(),
                                link.linkedAt()
                        )
                );
    }

    @ExceptionHandler(
            InvalidCustomerLinkAuthorizationException.class
    )
    public ResponseEntity<Map<String, String>> invalidRequest() {

        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(
                        Map.of(
                                "code",
                                "INVALID_CUSTOMER_LINK_CONFIRMATION",
                                "message",
                                "Não foi possível confirmar o relacionamento."
                        )
                );
    }

    public record ConfirmationResponse(
            UUID linkId,
            UUID tenantId,
            Instant linkedAt
    ) {
    }
}
