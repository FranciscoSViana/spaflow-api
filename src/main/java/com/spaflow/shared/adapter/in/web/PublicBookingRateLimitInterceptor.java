package com.spaflow.shared.adapter.in.web;

import com.spaflow.booking.adapter.in.web.PublicBookingController;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class PublicBookingRateLimitInterceptor
        implements HandlerInterceptor {

    private final RateLimitService rateLimit;
    private final ClientIpResolver ipResolver;

    public PublicBookingRateLimitInterceptor(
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

        if (!PublicBookingController.class.isAssignableFrom(
                method.getBeanType()
        )) {
            return true;
        }

        if (!"create".equals(method.getMethod().getName())) {
            return true;
        }

        rateLimit.enforce(
                "PUBLIC_BOOKING_CREATE_IP",
                ipResolver.resolve(request)
        );

        return true;
    }
}
