package com.spaflow.shared.security;

import org.springframework.http.HttpMethod;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.List;

public final class AuthenticationEndpointPolicy {

    private static final List<String> AUTHENTICATION_POST_PATHS =
            List.of(
                    "/api/v1/auth/login",
                    "/api/v1/auth/select-tenant",
                    "/api/v1/auth/refresh",
                    "/api/v1/auth/logout",

                    "/api/v1/platform/auth/login",
                    "/api/v1/platform/auth/refresh",
                    "/api/v1/platform/auth/logout",

                    "/api/v1/customer/auth/register",
                    "/api/v1/customer/auth/verify-email",
                    "/api/v1/customer/auth/resend-verification",
                    "/api/v1/customer/auth/forgot-password",
                    "/api/v1/customer/auth/reset-password",
                    "/api/v1/customer/auth/login",
                    "/api/v1/customer/auth/refresh",
                    "/api/v1/customer/auth/logout"
            );

    private AuthenticationEndpointPolicy() {
    }

    public static String[] postPaths() {

        return AUTHENTICATION_POST_PATHS
                .toArray(String[]::new);
    }

    public static RequestMatcher csrfProtectionMatcher() {

        var builder =
                PathPatternRequestMatcher.withDefaults();

        List<RequestMatcher> matchers =
                AUTHENTICATION_POST_PATHS
                        .stream()
                        .map(path ->
                                (RequestMatcher) builder.matcher(
                                        HttpMethod.POST,
                                        path
                                )
                        )
                        .toList();

        return new OrRequestMatcher(matchers);
    }
}
