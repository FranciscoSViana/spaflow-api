package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.usecase.CustomerLinkReviewApplicationService;
import com.spaflow.shared.security.AuthenticationContextResolver;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customers/link-requests")
@PreAuthorize("hasRole('TENANT_OWNER')")
public class CustomerLinkReviewController {

    private final CustomerLinkReviewApplicationService reviews;

    public CustomerLinkReviewController(
            CustomerLinkReviewApplicationService reviews
    ) {
        this.reviews = reviews;
    }

    @GetMapping("/{requestId}")
    public ResponseEntity<CustomerLinkRequestView> find(
            Authentication authentication,
            @PathVariable UUID requestId
    ) {

        var context = context(authentication);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        reviews.find(
                                context.userId(),
                                context.tenantId(),
                                requestId
                        )
                );
    }

    @PostMapping("/{requestId}/approve")
    public ResponseEntity<CustomerLinkRequestView> approve(
            Authentication authentication,
            @PathVariable UUID requestId,
            @Valid @RequestBody ApproveRequest body
    ) {

        var context = context(authentication);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        reviews.approve(
                                context.userId(),
                                context.tenantId(),
                                requestId,
                                body.customerId()
                        )
                );
    }

    @PostMapping("/{requestId}/reject")
    public ResponseEntity<Void> reject(
            Authentication authentication,
            @PathVariable UUID requestId
    ) {

        var context = context(authentication);

        reviews.reject(
                context.userId(),
                context.tenantId(),
                requestId
        );

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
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
                                "INVALID_CUSTOMER_LINK_REVIEW",
                                "message",
                                "Não foi possível revisar a solicitação."
                        )
                );
    }

    private ReviewContext context(
            Authentication authentication
    ) {

        if (!AuthenticationContextResolver.isTenant(
                authentication
        ) || !(authentication instanceof JwtAuthenticationToken token)) {

            throw new AccessDeniedException(
                    "Contexto administrativo inválido."
            );
        }

        return new ReviewContext(
                UUID.fromString(
                        token.getToken().getSubject()
                ),
                UUID.fromString(
                        token.getToken()
                                .getClaimAsString("tenant_id")
                )
        );
    }

    public record ApproveRequest(

            @NotNull
            UUID customerId

    ) {
    }

    private record ReviewContext(
            UUID userId,
            UUID tenantId
    ) {
    }
}
