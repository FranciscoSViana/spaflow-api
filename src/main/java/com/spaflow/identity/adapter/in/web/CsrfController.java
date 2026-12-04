package com.spaflow.identity.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class CsrfController {

    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> csrf(
            HttpServletRequest request
    ) {

        CsrfToken csrfToken =
                (CsrfToken) request.getAttribute(
                        CsrfToken.class.getName()
                );

        if (csrfToken == null) {

            throw new IllegalStateException(
                    "Token CSRF não disponível na requisição."
            );
        }

        CsrfResponse response = new CsrfResponse(
                csrfToken.getHeaderName(),
                csrfToken.getToken()
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    public record CsrfResponse(
            String headerName,
            String token
    ) {

        @Override
        public String toString() {

            return "CsrfResponse[" +
                    "headerName=" + headerName +
                    ", token=REDACTED]";
        }
    }
}
