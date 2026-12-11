package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class CustomerAuthenticationRateLimitInterceptorTest {

    private static final String IP =
            "192.0.2.10";

    private RateLimitService rateLimitService;

    private ClientIpResolver clientIpResolver;

    private CustomerAuthenticationRateLimitInterceptor interceptor;

    private HandlerMethod handler;

    @BeforeEach
    void setUp() throws Exception {

        rateLimitService =
                mock(RateLimitService.class);

        clientIpResolver =
                mock(ClientIpResolver.class);

        interceptor =
                new CustomerAuthenticationRateLimitInterceptor(
                        rateLimitService,
                        clientIpResolver
                );

        handler = new HandlerMethod(
                this,
                getClass().getDeclaredMethod(
                        "sampleHandler"
                )
        );
    }

    @ParameterizedTest
    @CsvSource({
            "register, CUSTOMER_REGISTER_IP",
            "login, CUSTOMER_LOGIN_IP",
            "verify-email, CUSTOMER_VERIFY_EMAIL_IP",
            "resend-verification, CUSTOMER_RESEND_VERIFICATION_IP",
            "forgot-password, CUSTOMER_FORGOT_PASSWORD_IP",
            "reset-password, CUSTOMER_RESET_PASSWORD_IP",
            "refresh, CUSTOMER_REFRESH_IP",
            "logout, CUSTOMER_LOGOUT_IP"
    })
    void shouldEnforcePolicy(
            String operation,
            String policy
    ) {

        var request = request(
                "POST",
                operation
        );

        when(clientIpResolver.resolve(request))
                .thenReturn(IP);

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        handler
                )
        );

        verify(rateLimitService)
                .enforce(policy, IP);
    }

    @Test
    void shouldIgnoreGetRequest() {

        assertTrue(
                interceptor.preHandle(
                        request("GET", "login"),
                        new MockHttpServletResponse(),
                        handler
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreUnknownEndpoint() {

        assertTrue(
                interceptor.preHandle(
                        request("POST", "unknown"),
                        new MockHttpServletResponse(),
                        handler
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreErrorDispatch() {

        var request = request(
                "POST",
                "login"
        );

        request.setDispatcherType(
                DispatcherType.ERROR
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        handler
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreNonControllerHandler() {

        assertTrue(
                interceptor.preHandle(
                        request("POST", "login"),
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldUseMatchedRouteInsteadOfRawUri() {

        var request = request(
                "POST",
                "login"
        );

        request.setRequestURI(
                "/application/api/v1/customer/auth/login"
        );

        when(clientIpResolver.resolve(request))
                .thenReturn(IP);

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        handler
                )
        );

        verify(rateLimitService)
                .enforce("CUSTOMER_LOGIN_IP", IP);
    }

    private MockHttpServletRequest request(
            String method,
            String operation
    ) {

        String path =
                "/api/v1/customer/auth/" + operation;

        var request =
                new MockHttpServletRequest(method, path);

        request.setDispatcherType(
                DispatcherType.REQUEST
        );

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                path
        );

        return request;
    }

    public void sampleHandler() {
    }
}
