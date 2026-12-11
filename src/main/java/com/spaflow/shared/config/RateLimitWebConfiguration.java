package com.spaflow.shared.config;

import com.spaflow.shared.adapter.in.web.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class RateLimitWebConfiguration
        implements WebMvcConfigurer {

    private final PublicOtpRateLimitInterceptor otpInterceptor;

    private final PublicBookingRateLimitInterceptor bookingInterceptor;

    private final PublicBookingAccessRateLimitInterceptor accessInterceptor;

    private final PublicBookingManagementRateLimitInterceptor managementInterceptor;

    private final AuthenticationRateLimitInterceptor authenticationInterceptor;

    public RateLimitWebConfiguration(
            PublicOtpRateLimitInterceptor otpInterceptor,
            PublicBookingRateLimitInterceptor bookingInterceptor,
            PublicBookingAccessRateLimitInterceptor accessInterceptor,
            PublicBookingManagementRateLimitInterceptor managementInterceptor,
            AuthenticationRateLimitInterceptor authenticationInterceptor
    ) {
        this.otpInterceptor = otpInterceptor;
        this.bookingInterceptor = bookingInterceptor;
        this.accessInterceptor = accessInterceptor;
        this.managementInterceptor = managementInterceptor;
        this.authenticationInterceptor = authenticationInterceptor;
    }

    @Override
    public void addInterceptors(
            InterceptorRegistry registry
    ) {

        registry.addInterceptor(authenticationInterceptor)
                .addPathPatterns(
                        "/api/v1/auth/login",
                        "/api/v1/auth/refresh",
                        "/api/v1/auth/logout",
                        "/api/v1/platform/auth/login",
                        "/api/v1/platform/auth/refresh",
                        "/api/v1/platform/auth/logout"
                );

        registry.addInterceptor(otpInterceptor)
                .addPathPatterns(
                        "/api/v1/public/*/customer-verifications",
                        "/api/v1/public/*/customer-verifications/**"
                );

        registry.addInterceptor(bookingInterceptor)
                .addPathPatterns(
                        "/api/v1/public/*/bookings"
                );

        registry.addInterceptor(accessInterceptor)
                .addPathPatterns(
                        "/api/v1/public/*/bookings/*/access-verifications",
                        "/api/v1/public/*/bookings/*/access-verifications/*/verify",
                        "/api/v1/public/*/bookings/*/access-verifications/*/resend"
                );

        registry.addInterceptor(managementInterceptor)
                .addPathPatterns(
                        "/api/v1/public/*/bookings/*",
                        "/api/v1/public/*/bookings/*/cancel",
                        "/api/v1/public/*/bookings/*/reschedule",
                        "/api/v1/public/*/bookings/*/availability"
                );
    }
}
