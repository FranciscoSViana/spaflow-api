package com.spaflow.shared.adapter.in.web;

import com.spaflow.booking.adapter.in.web.PublicBookingManagementController;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class PublicBookingManagementRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimit;

    private final ClientIpResolver ipResolver;

    public PublicBookingManagementRateLimitInterceptor(
            RateLimitService rateLimit,
            ClientIpResolver ipResolver
    ) {
        this.rateLimit = rateLimit;
        this.ipResolver = ipResolver;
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

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        if (!PublicBookingManagementController.class
                .isAssignableFrom(method.getBeanType())) {

            return true;
        }

        String policy = switch (method.getMethod().getName()) {

            case "find", "findRescheduleAvailability" -> "GET".equals(request.getMethod())
                    ? "BOOKING_ACCESS_READ_IP"
                    : null;

            case "cancel" -> "POST".equals(request.getMethod())
                    ? "BOOKING_ACCESS_CANCEL_IP"
                    : null;

            case "reschedule" -> "BOOKING_ACCESS_RESCHEDULE_IP";

            default -> null;
        };

        if (policy == null) {
            return true;
        }

        response.setHeader(
                HttpHeaders.CACHE_CONTROL,
                "no-store"
        );

        rateLimit.enforce(
                policy,
                ipResolver.resolve(request)
        );

        return true;
    }
}
