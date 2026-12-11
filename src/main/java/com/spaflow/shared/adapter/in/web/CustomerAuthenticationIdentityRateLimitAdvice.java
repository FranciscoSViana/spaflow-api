package com.spaflow.shared.adapter.in.web;

import com.spaflow.identity.adapter.in.web.CustomerAuthController;
import com.spaflow.identity.adapter.in.web.dto.CustomerEmailRequest;
import com.spaflow.identity.adapter.in.web.dto.CustomerLoginRequest;
import com.spaflow.identity.adapter.in.web.dto.CustomerRegisterRequest;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

import java.lang.reflect.Type;
import java.util.Locale;

@ControllerAdvice(
        assignableTypes = CustomerAuthController.class
)
public class CustomerAuthenticationIdentityRateLimitAdvice
        extends RequestBodyAdviceAdapter {

    private final RateLimitService rateLimitService;

    public CustomerAuthenticationIdentityRateLimitAdvice(
            RateLimitService rateLimitService
    ) {

        this.rateLimitService = rateLimitService;
    }

    @Override
    public boolean supports(
            MethodParameter methodParameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>>
                    converterType
    ) {

        Class<?> parameterType =
                methodParameter.getParameterType();

        return parameterType == CustomerRegisterRequest.class
                || parameterType == CustomerLoginRequest.class
                || parameterType == CustomerEmailRequest.class;
    }

    @Override
    public Object afterBodyRead(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>>
                    converterType
    ) {

        if (body instanceof CustomerRegisterRequest request) {

            enforce(
                    "CUSTOMER_REGISTER_IDENTITY",
                    request.email()
            );

        } else if (body instanceof CustomerLoginRequest request) {

            enforce(
                    "CUSTOMER_LOGIN_IDENTITY",
                    request.email()
            );

        } else if (body instanceof CustomerEmailRequest request) {

            if (parameter.getMethod() == null) {

                return body;
            }

            String policy = switch (
                    parameter.getMethod().getName()
                    ) {

                case "resendVerification" -> "CUSTOMER_RESEND_VERIFICATION_IDENTITY";

                case "forgotPassword" -> "CUSTOMER_FORGOT_PASSWORD_IDENTITY";

                default -> null;
            };

            if (policy != null) {

                enforce(policy, request.email());
            }
        }

        return body;
    }

    private void enforce(
            String policy,
            String email
    ) {

        if (email == null) {

            return;
        }

        String normalized =
                email.trim().toLowerCase(Locale.ROOT);

        if (normalized.isBlank()
                || normalized.length() > 254) {

            return;
        }

        rateLimitService.enforce(
                policy,
                normalized
        );
    }
}
