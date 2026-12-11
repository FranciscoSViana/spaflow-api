package com.spaflow.booking.adapter.in.web;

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

import java.util.UUID;

@Component
public class CustomerBookingRateLimitInterceptor
        implements HandlerInterceptor {

    public static final String POLICY =
            "CUSTOMER_BOOKING_CREATE";

    public static final String ENDPOINT =
            "/api/v1/customer/spas/{slug}/bookings";

    private final RateLimitService rateLimit;

    public CustomerBookingRateLimitInterceptor(
            RateLimitService rateLimit
    ) {

        this.rateLimit = rateLimit;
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

        if (!"POST".equals(request.getMethod())) {

            return true;
        }

        Object pattern = request.getAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE
        );

        if (!ENDPOINT.equals(String.valueOf(pattern))) {

            return true;
        }

        var authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();

        if (!(authentication instanceof
                JwtAuthenticationToken jwt)
                || !jwt.isAuthenticated()) {

            throw denied();
        }

        if (!"CUSTOMER".equals(
                jwt.getToken().getClaimAsString("context")
        )) {

            throw denied();
        }

        UUID userId;

        try {

            String subject = jwt.getToken().getSubject();

            userId = UUID.fromString(subject);

            if (!userId.toString().equals(subject)) {

                throw denied();
            }

        } catch (IllegalArgumentException |
                 NullPointerException exception) {

            throw denied();
        }

        rateLimit.enforce(
                POLICY,
                userId.toString()
        );

        return true;
    }

    private AccessDeniedException denied() {

        return new AccessDeniedException(
                "Identidade CUSTOMER inválida."
        );
    }
}
