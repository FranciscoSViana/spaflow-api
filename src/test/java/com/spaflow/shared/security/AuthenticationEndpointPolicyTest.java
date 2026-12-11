package com.spaflow.shared.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationEndpointPolicyTest {

    private static final Set<String> EXPECTED_PATHS =
            Set.of(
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

    @Test
    void shouldExposeOnlySupportedAuthenticationPaths() {

        String[] paths =
                AuthenticationEndpointPolicy.postPaths();

        assertEquals(
                EXPECTED_PATHS,
                Set.of(paths)
        );

        assertEquals(15, paths.length);
    }

    @ParameterizedTest
    @MethodSource("authenticationPaths")
    void shouldRequireCsrfForAuthenticationPost(
            String path
    ) {

        assertTrue(
                AuthenticationEndpointPolicy
                        .csrfProtectionMatcher()
                        .matches(request("POST", path))
        );
    }

    @ParameterizedTest
    @MethodSource("authenticationPaths")
    void shouldNotRequireCsrfForGet(
            String path
    ) {

        assertFalse(
                AuthenticationEndpointPolicy
                        .csrfProtectionMatcher()
                        .matches(request("GET", path))
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/auth/unknown",
            "/api/v1/platform/auth/unknown",
            "/api/v1/customer/auth/unknown",
            "/api/v1/customer/me",
            "/api/v1/bookings",
            "/api/v1/public/spa-da-lu/bookings",
            "/api/v1/financial/payments"
    })
    void shouldNotMatchUnrelatedPostEndpoints(
            String path
    ) {

        assertFalse(
                AuthenticationEndpointPolicy
                        .csrfProtectionMatcher()
                        .matches(request("POST", path))
        );
    }

    @Test
    void shouldReturnIndependentPathArrays() {

        String[] first =
                AuthenticationEndpointPolicy.postPaths();

        first[0] = "/invalid";

        assertEquals(
                EXPECTED_PATHS,
                Set.of(
                        AuthenticationEndpointPolicy.postPaths()
                )
        );
    }

    static Stream<String> authenticationPaths() {

        return EXPECTED_PATHS.stream();
    }

    private MockHttpServletRequest request(
            String method,
            String path
    ) {

        MockHttpServletRequest request =
                new MockHttpServletRequest(method, path);

        request.setServletPath(path);

        return request;
    }
}
