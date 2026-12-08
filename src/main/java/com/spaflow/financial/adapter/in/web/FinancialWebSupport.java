package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.adapter.in.web.dto.FinancialResponses.PageResponse;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.FinancialUseCase.OperationResult;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;
import java.util.function.Function;

final class FinancialWebSupport {

    private FinancialWebSupport() {
    }

    static UUID tenantId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Identidade autenticada obrigatória."
            );
        }

        return parseUuid(
                jwt.getClaimAsString("tenant_id")
        );
    }

    static UUID actorId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Identidade autenticada obrigatória."
            );
        }

        return parseUuid(jwt.getSubject());
    }

    private static UUID parseUuid(String value) {

        if (value == null || value.isBlank()) {

            throw new AccessDeniedException(
                    "Identidade financeira inválida."
            );
        }

        try {

            return UUID.fromString(value);

        } catch (IllegalArgumentException exception) {

            throw new AccessDeniedException(
                    "Identidade financeira inválida."
            );
        }
    }

    static <T> ResponseEntity<T> ok(T body) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    static <T> ResponseEntity<T> created(T body) {

        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    static <T, R> ResponseEntity<R> operation(
            OperationResult<T> result,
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

    static <T, R> PageResponse<R> page(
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
