package com.spaflow.shared.config;

import com.spaflow.shared.adapter.in.web.CustomerAuthenticationRateLimitInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class CustomerAuthenticationWebConfiguration
        implements WebMvcConfigurer {

    private final CustomerAuthenticationRateLimitInterceptor
            interceptor;

    public CustomerAuthenticationWebConfiguration(
            CustomerAuthenticationRateLimitInterceptor interceptor
    ) {

        this.interceptor = interceptor;
    }

    @Override
    public void addInterceptors(
            InterceptorRegistry registry
    ) {

        registry.addInterceptor(interceptor)
                .addPathPatterns(
                        "/api/v1/customer/auth/**"
                );
    }
}
