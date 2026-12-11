package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;

@Component
public class CustomerAuthenticationRateLimitInterceptor
        implements HandlerInterceptor {

    private static final Map<String, String> POLICIES =
            Map.of(
                    "/api/v1/customer/auth/register",
                    "CUSTOMER_REGISTER_IP",

                    "/api/v1/customer/auth/login",
                    "CUSTOMER_LOGIN_IP",

                    "/api/v1/customer/auth/verify-email",
                    "CUSTOMER_VERIFY_EMAIL_IP",

                    "/api/v1/customer/auth/resend-verification",
                    "CUSTOMER_RESEND_VERIFICATION_IP",

                    "/api/v1/customer/auth/forgot-password",
                    "CUSTOMER_FORGOT_PASSWORD_IP",

                    "/api/v1/customer/auth/reset-password",
                    "CUSTOMER_RESET_PASSWORD_IP",

                    "/api/v1/customer/auth/refresh",
                    "CUSTOMER_REFRESH_IP",

                    "/api/v1/customer/auth/logout",
                    "CUSTOMER_LOGOUT_IP"
            );

    private final RateLimitService rateLimitService;

    private final ClientIpResolver clientIpResolver;

    public CustomerAuthenticationRateLimitInterceptor(
            RateLimitService rateLimitService,
            ClientIpResolver clientIpResolver
    ) {

        this.rateLimitService = rateLimitService;
        this.clientIpResolver = clientIpResolver;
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

        if (!(handler instanceof HandlerMethod)) {

            return true;
        }

        Object matchedPattern =
                request.getAttribute(
                        HandlerMapping
                                .BEST_MATCHING_PATTERN_ATTRIBUTE
                );

        if (matchedPattern == null) {

            return true;
        }

        String policy =
                POLICIES.get(matchedPattern.toString());

        if (policy == null) {

            return true;
        }

        rateLimitService.enforce(
                policy,
                clientIpResolver.resolve(request)
        );

        return true;
    }
}
