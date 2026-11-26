package com.spaflow.booking.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Pattern;

@Component
public class PublicBookingBearerTokenResolver {

    private static final Pattern BEARER_PATTERN =
            Pattern.compile(
                    "^Bearer ([A-Za-z0-9_-]{43})$",
                    Pattern.CASE_INSENSITIVE
            );

    public String resolve(HttpServletRequest request) {

        var headers = request.getHeaders(
                HttpHeaders.AUTHORIZATION
        );

        if (headers == null || !headers.hasMoreElements()) {
            throw unauthorized();
        }

        String authorization = headers.nextElement();

        if (headers.hasMoreElements()) {
            throw unauthorized();
        }

        if (authorization == null
                || authorization.length() != 50) {

            throw unauthorized();
        }

        var matcher = BEARER_PATTERN.matcher(
                authorization
        );

        if (!matcher.matches()) {
            throw unauthorized();
        }

        return matcher.group(1);
    }

    private ResponseStatusException unauthorized() {

        return new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Credencial de agendamento inválida ou expirada."
        );
    }
}
