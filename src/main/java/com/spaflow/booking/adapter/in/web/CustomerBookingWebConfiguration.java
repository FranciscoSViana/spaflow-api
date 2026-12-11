package com.spaflow.booking.adapter.in.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class CustomerBookingWebConfiguration
        implements WebMvcConfigurer {

    private final CustomerBookingRateLimitInterceptor interceptor;

    public CustomerBookingWebConfiguration(
            CustomerBookingRateLimitInterceptor interceptor
    ) {

        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(
            InterceptorRegistry registry
    ) {

        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        "/api/v1/customer/spas/*/bookings"
                );
    }
}
