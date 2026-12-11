package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Map;

@Component
public class AuthenticationRateLimitInterceptor
        implements HandlerInterceptor {

    private static final Map<String, String> POLICIES =
            Map.of(
                    "/api/v1/auth/login",
                    "TENANT_LOGIN_IP",

                    "/api/v1/auth/refresh",
                    "TENANT_REFRESH_IP",

                    "/api/v1/auth/logout",
                    "TENANT_LOGOUT_IP",

                    "/api/v1/platform/auth/login",
                    "PLATFORM_LOGIN_IP",

                    "/api/v1/platform/auth/refresh",
                    "PLATFORM_REFRESH_IP",

                    "/api/v1/platform/auth/logout",
                    "PLATFORM_LOGOUT_IP"
            );

    private final RateLimitService rateLimitService;

    private final ClientIpResolver clientIpResolver;

    public AuthenticationRateLimitInterceptor(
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

        String path = request.getRequestURI()
                .substring(request.getContextPath().length());

        String policy = POLICIES.get(path);

        if (policy == null) {
            return true;
        }

        String clientIp =
                clientIpResolver.resolve(request);

        rateLimitService.enforce(
                policy,
                clientIp
        );

        return true;
    }
}
