package com.spaflow.shared.adapter.in.web;

import com.spaflow.booking.adapter.in.web.PublicBookingAccessVerificationController;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class PublicBookingAccessRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimit;

    private final ClientIpResolver ipResolver;

    public PublicBookingAccessRateLimitInterceptor(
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

        if (!"POST".equals(request.getMethod())) {
            return true;
        }

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        if (!PublicBookingAccessVerificationController.class
                .isAssignableFrom(method.getBeanType())) {
            return true;
        }

        String policy = switch (
                method.getMethod().getName()
                ) {

            case "start" -> "BOOKING_ACCESS_START_IP";

            case "verify" -> "BOOKING_ACCESS_VERIFY_IP";

            case "resend" -> "BOOKING_ACCESS_RESEND_IP";

            default -> null;
        };

        if (policy != null) {

            response.setHeader(
                    "Cache-Control",
                    "no-store"
            );

            rateLimit.enforce(
                    policy,
                    ipResolver.resolve(request)
            );
        }

        return true;
    }
}
