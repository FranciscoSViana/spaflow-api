package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.LoginRequest;
import com.spaflow.identity.adapter.in.web.dto.PlatformLoginRequest;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.lang.reflect.Type;
import java.util.Locale;

@ControllerAdvice(assignableTypes = {
        AuthController.class,
        PlatformAuthController.class
})
public class AuthenticationIdentityRateLimitAdvice
        extends RequestBodyAdviceAdapter {

    private final RateLimitService rateLimitService;

    public AuthenticationIdentityRateLimitAdvice(
            RateLimitService rateLimitService
    ) {
        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean supports(
            MethodParameter methodParameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType
    ) {

        Class<?> parameterType =
                methodParameter.getParameterType();

        return parameterType == LoginRequest.class
                || parameterType == PlatformLoginRequest.class;
    }

    @Override
    public Object afterBodyRead(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType
    ) {

        if (body instanceof LoginRequest request) {

            enforce(
                    "TENANT_LOGIN_IDENTITY",
                    request.email()
            );

        } else if (body instanceof PlatformLoginRequest request) {

            enforce(
                    "PLATFORM_LOGIN_IDENTITY",
                    request.email()
            );
        }

        return body;
    }

    private void enforce(
            String policy,
            String email
    ) {

        if (email == null || email.length() > 254) {
            return;
        }

        String normalizedEmail = email
                .trim()
                .toLowerCase(Locale.ROOT);

        if (normalizedEmail.isBlank()) {
            return;
        }

        rateLimitService.enforce(
                policy,
                normalizedEmail
        );
    }
}
