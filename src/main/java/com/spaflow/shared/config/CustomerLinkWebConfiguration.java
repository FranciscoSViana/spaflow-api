package com.spaflow.shared.config;

import com.spaflow.shared.adapter.in.web.CustomerLinkRateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class CustomerLinkWebConfiguration
        implements WebMvcConfigurer {

    private final CustomerLinkRateLimitInterceptor interceptor;

    public CustomerLinkWebConfiguration(
            CustomerLinkRateLimitInterceptor interceptor
    ) {
        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(
            InterceptorRegistry registry
    ) {

        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        "/api/v1/customer/link-requests",
                        "/api/v1/customer/link-requests/**",
                        "/api/v1/customers/link-requests/**"
                );
    }
}
