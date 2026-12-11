package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

@Component
public class CustomerLinkRateLimitInterceptor
        implements HandlerInterceptor {

    private static final Map<String, String> POLICIES =
            Map.of(
                    "POST /api/v1/customer/link-requests",
                    "CUSTOMER_LINK_REQUEST",

                    "POST /api/v1/customer/link-requests/{requestId}/confirm",
                    "CUSTOMER_LINK_CONFIRM",

                    "DELETE /api/v1/customer/link-requests/{requestId}",
                    "CUSTOMER_LINK_CANCEL",

                    "POST /api/v1/customers/link-requests/{requestId}/approve",
                    "CUSTOMER_LINK_REVIEW",

                    "POST /api/v1/customers/link-requests/{requestId}/reject",
                    "CUSTOMER_LINK_REVIEW"
            );

    private final RateLimitService rateLimitService;

    public CustomerLinkRateLimitInterceptor(
            RateLimitService rateLimitService
    ) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean preHandle(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler
    ) {

        if (request.getDispatcherType()
                != DispatcherType.REQUEST) {

            return true;
        }

        Object pattern = request.getAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE
        );

        if (pattern == null) {
            return true;
        }

        String operation =
                request.getMethod() + " " + pattern;

        String policy = POLICIES.get(operation);

        if (policy == null) {
            return true;
        }

        var authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()) {

            throw new AccessDeniedException(
                    "Autenticação obrigatória."
            );
        }

        UUID userId;

        try {

            userId = UUID.fromString(
                    token.getToken().getSubject()
            );

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw new AccessDeniedException(
                    "Identidade inválida."
            );
        }

        rateLimitService.enforce(
                policy,
                userId.toString()
        );

        return true;
    }
}
