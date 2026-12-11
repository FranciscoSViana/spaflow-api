package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetailsView;
import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.CustomerLinkRequestUseCase;
import com.spaflow.customer.application.port.in.FindCustomerLinkRequestDetailsUseCase;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer/link-requests")
@PreAuthorize("@customerAuthorization.canAccess(authentication)")
public class CustomerLinkRequestController {

    private final CustomerLinkRequestUseCase requests;

    private final FindCustomerLinkRequestDetailsUseCase details;

    public CustomerLinkRequestController(
            CustomerLinkRequestUseCase requests,
            FindCustomerLinkRequestDetailsUseCase details
    ) {

        this.requests = requests;
        this.details = details;
    }

    @PostMapping
    public ResponseEntity<CustomerLinkRequestView> request(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateRequest body
    ) {

        return ResponseEntity
                .status(HttpStatus.ACCEPTED)
                .cacheControl(CacheControl.noStore())
                .body(
                        requests.request(
                                userId(jwt),
                                body.spaSlug()
                        )
                );
    }

    @GetMapping("/{requestId}")
    public ResponseEntity<CustomerLinkRequestDetailsView> find(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID requestId
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        details.find(
                                userId(jwt),
                                requestId
                        )
                );
    }

    @DeleteMapping("/{requestId}")
    public ResponseEntity<Void> cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID requestId
    ) {

        requests.cancel(
                userId(jwt),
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
                                "INVALID_CUSTOMER_LINK_REQUEST",
                                "message",
                                "Não foi possível processar a solicitação."
                        )
                );
    }

    private UUID userId(Jwt jwt) {

        if (jwt == null) {

            throw new InvalidCustomerLinkAuthorizationException();
        }

        try {

            return UUID.fromString(jwt.getSubject());

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw new InvalidCustomerLinkAuthorizationException();
        }
    }

    public record CreateRequest(

            @NotBlank
            @Size(max = 150)
            String spaSlug

    ) {
    }
}
