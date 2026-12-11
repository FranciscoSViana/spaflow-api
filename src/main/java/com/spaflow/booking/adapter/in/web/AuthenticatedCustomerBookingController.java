package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.CreateAuthenticatedCustomerBookingRequest;
import com.spaflow.booking.adapter.in.web.dto.PublicBookingResponse;
import com.spaflow.booking.application.usecase.CreateAuthenticatedCustomerBookingUseCase;
import com.spaflow.customer.application.exception.CustomerRelationshipRequiredException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/customer/spas/{slug}/bookings",
        produces = MediaType.APPLICATION_JSON_VALUE
)
@PreAuthorize("@customerAuthorization.canAccess(authentication)")
@Tag(
        name = "Customer Booking",
        description = "Agendamento autenticado de clientes globais"
)
public class AuthenticatedCustomerBookingController {

    private final CreateAuthenticatedCustomerBookingUseCase createBooking;

    public AuthenticatedCustomerBookingController(
            CreateAuthenticatedCustomerBookingUseCase createBooking
    ) {

        this.createBooking = createBooking;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Criar agendamento autenticado CUSTOMER"
    )
    public ResponseEntity<PublicBookingResponse> create(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable String slug,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody
            CreateAuthenticatedCustomerBookingRequest request
    ) {

        var command =
                new CreateAuthenticatedCustomerBookingUseCase.Command(
                        request.serviceId(),
                        request.professionalId(),
                        request.start(),
                        request.phone(),
                        request.customerMessage()
                );

        var result = createBooking.execute(
                userId(jwt),
                slug,
                key,
                command
        );

        return ResponseEntity
                .status(
                        result.replayed()
                                ? HttpStatus.OK
                                : HttpStatus.CREATED
                )
                .header(
                        "Idempotency-Replayed",
                        Boolean.toString(result.replayed())
                )
                .cacheControl(CacheControl.noStore())
                .body(
                        PublicBookingResponse.from(
                                result.booking()
                        )
                );
    }

    @ExceptionHandler(
            CustomerRelationshipRequiredException.class
    )
    public ResponseEntity<Map<String, String>> relationshipRequired() {

        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .cacheControl(CacheControl.noStore())
                .body(
                        Map.of(
                                "code",
                                "CUSTOMER_RELATIONSHIP_REQUIRED",
                                "message",
                                "Solicite a vinculação segura "
                                        + "com o estabelecimento."
                        )
                );
    }

    private UUID userId(Jwt jwt) {

        if (jwt == null || jwt.getSubject() == null) {

            throw new AccessDeniedException(
                    "Identidade CUSTOMER inválida."
            );
        }

        try {

            return UUID.fromString(jwt.getSubject());

        } catch (IllegalArgumentException exception) {

            throw new AccessDeniedException(
                    "Identidade CUSTOMER inválida."
            );
        }
    }
}
