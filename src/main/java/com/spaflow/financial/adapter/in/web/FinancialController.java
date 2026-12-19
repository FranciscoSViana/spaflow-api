package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.adapter.in.web.dto.FinancialRequests.ApplyDiscountRequest;
import com.spaflow.financial.adapter.in.web.dto.FinancialRequests.CreateReceivableRequest;
import com.spaflow.financial.adapter.in.web.dto.FinancialRequests.RegisterPaymentRequest;
import com.spaflow.financial.adapter.in.web.dto.FinancialRequests.RegisterRefundRequest;
import com.spaflow.financial.adapter.in.web.dto.FinancialResponses.*;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.FinancialQueryUseCase;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.ReceivableStatus;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;
import java.util.function.Function;

@RestController
@RequestMapping("/api/v1/financial")
public class FinancialController {

    private final FinancialRecordResponseMapper recordMapper;

    private final FinancialUseCase financial;

    private final FinancialQueryUseCase queries;

    public FinancialController(
            FinancialUseCase financial,
            FinancialQueryUseCase queries,
            FinancialRecordResponseMapper recordMapper
    ) {

        this.financial = financial;
        this.queries = queries;
        this.recordMapper = recordMapper;
    }

    @PostMapping("/receivables")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.manage')"
    )
    public ResponseEntity<ReceivableResponse> createReceivable(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CreateReceivableRequest request
    ) {

        var result = financial.createReceivable(
                tenantId(jwt),
                request.appointmentId()
        );

        return operationResponse(
                result,
                value -> recordMapper.receivableResponse(tenantId(jwt), value)
        );
    }

    @GetMapping("/receivables")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<ReceivableResponse>>
    findReceivables(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false)
            UUID appointmentId,
            @RequestParam(required = false)
            ReceivableStatus status,
            @RequestParam(defaultValue = "0")
            int page,
            @RequestParam(defaultValue = "20")
            int size
    ) {

        var result = queries.findReceivables(
                tenantId(jwt),
                appointmentId,
                status,
                page,
                size
        );

        return readResponse(
                recordMapper.receivableResponsePage(tenantId(jwt), result)
        );
    }

    @GetMapping("/receivables/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.read')"
    )
    public ResponseEntity<ReceivableDetailsResponse>
    getReceivable(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        var details = financial.getReceivable(
                tenantId(jwt),
                id
        );

        return readResponse(
                recordMapper.receivableDetailsResponse(tenantId(jwt), details)
        );
    }

    @GetMapping("/receivables/{id}/payments")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<PaymentResponse>>
    findPayments(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0")
            int page,
            @RequestParam(defaultValue = "20")
            int size
    ) {

        var result = queries.findPayments(
                tenantId(jwt),
                id,
                page,
                size
        );

        return readResponse(
                recordMapper.paymentResponsePage(tenantId(jwt), result)
        );
    }

    @GetMapping("/receivables/{id}/refunds")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<RefundResponse>>
    findRefunds(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0")
            int page,
            @RequestParam(defaultValue = "20")
            int size
    ) {

        var result = queries.findRefunds(
                tenantId(jwt),
                id,
                page,
                size
        );

        return readResponse(
                recordMapper.refundResponsePage(tenantId(jwt), result)
        );
    }

    @GetMapping("/receivables/{id}/discounts")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<DiscountResponse>>
    findDiscounts(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0")
            int page,
            @RequestParam(defaultValue = "20")
            int size
    ) {

        var result = queries.findDiscounts(
                tenantId(jwt),
                id,
                page,
                size
        );

        return readResponse(
                recordMapper.discountResponsePage(tenantId(jwt), result)
        );
    }

    @PostMapping("/receivables/{id}/discounts")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.discount.manage')"
    )
    public ResponseEntity<DiscountResponse> applyDiscount(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key")
            String key,
            @Valid @RequestBody ApplyDiscountRequest request
    ) {

        var command = new FinancialUseCase.DiscountCommand(
                tenantId(jwt),
                id,
                actorId(jwt),
                Money.of(request.discount()),
                request.reason(),
                key
        );

        return operationResponse(
                financial.applyDiscount(command),
                value -> recordMapper.discountResponse(tenantId(jwt), value)
        );
    }

    @PostMapping("/receivables/{id}/payments")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.payment.execute')"
    )
    public ResponseEntity<PaymentResponse> registerPayment(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key")
            String key,
            @Valid @RequestBody RegisterPaymentRequest request
    ) {

        var command = new FinancialUseCase.PaymentCommand(
                tenantId(jwt),
                id,
                actorId(jwt),
                Money.of(request.amount()),
                request.method(),
                request.notes(),
                request.receivedAt(),
                key
        );

        return operationResponse(
                financial.registerPayment(command),
                value -> recordMapper.paymentResponse(tenantId(jwt), value)
        );
    }

    @PostMapping("/payments/{id}/refunds")
    @PreAuthorize(
            "@tenantPermissionGuard.can(" +
                    "authentication, 'tenant.finance.refund.execute')"
    )
    public ResponseEntity<RefundResponse> registerRefund(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key")
            String key,
            @Valid @RequestBody RegisterRefundRequest request
    ) {

        var command = new FinancialUseCase.RefundCommand(
                tenantId(jwt),
                id,
                actorId(jwt),
                Money.of(request.amount()),
                request.reason(),
                request.refundedAt(),
                key
        );

        return operationResponse(
                financial.registerRefund(command),
                value -> recordMapper.refundResponse(tenantId(jwt), value)
        );
    }

    private static UUID tenantId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Contexto autenticado obrigatório."
            );
        }

        return requireUuid(
                jwt.getClaimAsString("tenant_id")
        );
    }

    private static UUID actorId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Contexto autenticado obrigatório."
            );
        }

        return requireUuid(
                jwt.getSubject()
        );
    }

    private static UUID requireUuid(String value) {

        if (value == null || value.isBlank()) {

            throw new AccessDeniedException(
                    "Contexto autenticado inválido."
            );
        }

        try {

            return UUID.fromString(value);

        } catch (IllegalArgumentException exception) {

            throw new AccessDeniedException(
                    "Contexto autenticado inválido."
            );
        }
    }

    private static <T> ResponseEntity<T> readResponse(
            T value
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(value);
    }

    private static <T, R> ResponseEntity<R> operationResponse(
            FinancialUseCase.OperationResult<T> result,
            Function<T, R> mapper
    ) {

        HttpStatus status = result.replayed()
                ? HttpStatus.OK
                : HttpStatus.CREATED;

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .header(
                        "Idempotency-Replayed",
                        Boolean.toString(result.replayed())
                )
                .body(mapper.apply(result.value()));
    }

    private static <T, R> PageResponse<R> mapPage(
            FinancialPage<T> page,
            Function<T, R> mapper
    ) {

        return new PageResponse<>(
                page.content()
                        .stream()
                        .map(mapper)
                        .toList(),
                page.page(),
                page.size(),
                page.hasNext()
        );
    }
}
