package com.spaflow.notification.adapter.in.web;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

final class NotificationWebSupport {

    private NotificationWebSupport() {
    }

    static UUID tenantId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Contexto autenticado obrigatório."
            );
        }

        return requireUuid(
                jwt.getClaimAsString("tenant_id")
        );
    }

    static UUID actorId(Jwt jwt) {

        if (jwt == null) {

            throw new AccessDeniedException(
                    "Contexto autenticado obrigatório."
            );
        }

        return requireUuid(
                jwt.getSubject()
        );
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
}
