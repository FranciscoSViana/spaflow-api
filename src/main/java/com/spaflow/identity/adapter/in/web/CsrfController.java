package com.spaflow.identity.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class CsrfController {

    @GetMapping("/csrf")
    public CsrfResponse csrf(HttpServletRequest request) {

        CsrfToken csrfToken = (CsrfToken) request.getAttribute(
                CsrfToken.class.getName()
        );

        Object csrfAlias = request.getAttribute("_csrf");

        System.out.println("=== CSRF CONTROLLER ===");

        System.out.println(
                "Token principal: " +
                        (csrfToken == null
                                ? "null"
                                : csrfToken.getClass().getName())
        );

        System.out.println(
                "Alias _csrf: " +
                        (csrfAlias == null
                                ? "null"
                                : csrfAlias.getClass().getName())
        );

        System.out.println(
                "Sessão existente: " +
                        (request.getSession(false) != null)
        );

        if (csrfToken == null) {
            throw new IllegalStateException(
                    "Token CSRF não disponível na requisição."
            );
        }

        System.out.println(
                "Header: " + csrfToken.getHeaderName()
        );

        return new CsrfResponse(
                csrfToken.getHeaderName(),
                csrfToken.getToken()
        );
    }

    public record CsrfResponse(
            String headerName,
            String token
    ) {
    }
}
