package com.spaflow.shared.adapter.in.web;

import com.spaflow.customer.adapter.in.web.PublicCustomerVerificationController;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class PublicOtpRateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;

    private final ClientIpResolver clientIpResolver;

    public PublicOtpRateLimitInterceptor(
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

        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }

        if (!PublicCustomerVerificationController.class
                .isAssignableFrom(method.getBeanType())) {

            return true;
        }

        String policy = switch (
                method.getMethod().getName()
                ) {

            case "start" -> "OTP_START_IP";

            case "verify" -> "OTP_VERIFY_IP";

            case "resend" -> "OTP_RESEND_IP";

            default -> null;
        };

        if (policy == null) {
            return true;
        }

        String clientIp = clientIpResolver.resolve(request);

        rateLimitService.enforce(
                policy,
                clientIp
        );

        return true;
    }
}
