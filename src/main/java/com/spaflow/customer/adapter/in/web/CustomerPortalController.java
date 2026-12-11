package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.application.dto.CustomerPortalView;
import com.spaflow.customer.application.port.in.CustomerPortalQueryUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/customer")
@PreAuthorize("@customerAuthorization.canAccess(authentication)")
@Tag(
        name = "Portal do cliente",
        description = "Perfil, estabelecimentos e histórico próprio."
)
public class CustomerPortalController {

    private final CustomerPortalQueryUseCase queries;

    public CustomerPortalController(
            CustomerPortalQueryUseCase queries
    ) {
        this.queries = queries;
    }

    @GetMapping("/me")
    @Operation(summary = "Consultar perfil próprio")
    public ResponseEntity<CustomerPortalView.Profile> profile(
            @AuthenticationPrincipal Jwt jwt
    ) {
        return response(
                queries.profile(userId(jwt))
                        .orElseThrow(this::notFound)
        );
    }

    @GetMapping("/spas")
    @Operation(summary = "Listar spas vinculados")
    public ResponseEntity<
            CustomerPortalView.Page<CustomerPortalView.Spa>>
    spas(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        validatePagination(page, size);

        return response(
                queries.spas(
                        userId(jwt),
                        page,
                        size
                )
        );
    }

    @GetMapping("/bookings")
    @Operation(summary = "Listar agendamentos próprios")
    public ResponseEntity<
            CustomerPortalView.Page<CustomerPortalView.Booking>>
    bookings(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        validatePagination(page, size);

        return response(
                queries.bookings(
                        userId(jwt),
                        tenantId,
                        page,
                        size
                )
        );
    }

    @GetMapping("/bookings/{bookingId}")
    @Operation(summary = "Consultar agendamento próprio")
    public ResponseEntity<CustomerPortalView.Booking> booking(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID bookingId
    ) {
        return response(
                queries.booking(
                        userId(jwt),
                        bookingId
                ).orElseThrow(this::notFound)
        );
    }

    @GetMapping("/payments")
    @Operation(summary = "Listar pagamentos próprios")
    public ResponseEntity<
            CustomerPortalView.Page<CustomerPortalView.Payment>>
    payments(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID tenantId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        validatePagination(page, size);

        return response(
                queries.payments(
                        userId(jwt),
                        tenantId,
                        page,
                        size
                )
        );
    }

    @GetMapping("/payments/{paymentId}")
    @Operation(summary = "Consultar pagamento próprio")
    public ResponseEntity<CustomerPortalView.Payment> payment(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID paymentId
    ) {
        return response(
                queries.payment(
                        userId(jwt),
                        paymentId
                ).orElseThrow(this::notFound)
        );
    }

    private UUID userId(Jwt jwt) {

        if (jwt == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED
            );
        }

        try {
            return UUID.fromString(jwt.getSubject());
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED
            );
        }
    }

    private void validatePagination(
            int page,
            int size
    ) {
        if (page < 0
                || page > 10_000
                || size < 1
                || size > 100) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Parâmetros de paginação inválidos."
            );
        }
    }

    private ResponseStatusException notFound() {
        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Recurso não encontrado."
        );
    }

    private <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
