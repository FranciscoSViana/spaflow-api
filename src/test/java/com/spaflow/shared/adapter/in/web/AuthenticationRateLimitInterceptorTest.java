package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class AuthenticationRateLimitInterceptorTest {

    private static final String CLIENT_IP =
            "192.0.2.10";

    private RateLimitService rateLimitService;

    private ClientIpResolver clientIpResolver;

    private AuthenticationRateLimitInterceptor interceptor;

    private HandlerMethod handler;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() throws Exception {

        rateLimitService =
                mock(RateLimitService.class);

        clientIpResolver =
                mock(ClientIpResolver.class);

        interceptor =
                new AuthenticationRateLimitInterceptor(
                        rateLimitService,
                        clientIpResolver
                );

        handler = new HandlerMethod(
                new TestController(),
                TestController.class.getMethod("execute")
        );

        response = new MockHttpServletResponse();
    }

    @ParameterizedTest
    @CsvSource({
            "/api/v1/auth/login,TENANT_LOGIN_IP",
            "/api/v1/auth/refresh,TENANT_REFRESH_IP",
            "/api/v1/auth/logout,TENANT_LOGOUT_IP",
            "/api/v1/platform/auth/login,PLATFORM_LOGIN_IP",
            "/api/v1/platform/auth/refresh,PLATFORM_REFRESH_IP",
            "/api/v1/platform/auth/logout,PLATFORM_LOGOUT_IP"
    })
    void shouldEnforceAuthenticationPolicy(
            String path,
            String policy
    ) {

        var request = request("POST", path);

        when(clientIpResolver.resolve(request))
                .thenReturn(CLIENT_IP);

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );

        verify(rateLimitService)
                .enforce(policy, CLIENT_IP);

        verifyNoMoreInteractions(rateLimitService);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "GET",
            "PUT",
            "PATCH",
            "DELETE",
            "OPTIONS",
            "HEAD"
    })
    void shouldIgnoreOtherHttpMethods(
            String method
    ) {

        var request = request(
                method,
                "/api/v1/platform/auth/login"
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );

        verifyNoInteractions(
                rateLimitService,
                clientIpResolver
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/v1/auth/csrf",
            "/api/v1/platform/auth/unknown",
            "/api/v1/bookings",
            "/api/v1/customer/auth/login",
            "/api/v1/public/spa-da-lu/bookings"
    })
    void shouldIgnoreUnrelatedEndpoints(
            String path
    ) {

        var request = request("POST", path);

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );

        verifyNoInteractions(
                rateLimitService,
                clientIpResolver
        );
    }

    @Test
    void shouldSupportContextPath() {

        var request = request(
                "POST",
                "/spaflow/api/v1/platform/auth/login"
        );

        request.setContextPath("/spaflow");

        when(clientIpResolver.resolve(request))
                .thenReturn(CLIENT_IP);

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );

        verify(rateLimitService)
                .enforce(
                        "PLATFORM_LOGIN_IP",
                        CLIENT_IP
                );
    }

    @Test
    void shouldIgnoreErrorDispatch() {

        var request = request(
                "POST",
                "/api/v1/platform/auth/login"
        );

        request.setDispatcherType(
                DispatcherType.ERROR
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );

        verifyNoInteractions(
                rateLimitService,
                clientIpResolver
        );
    }

    @Test
    void shouldIgnoreNonControllerHandler() {

        var request = request(
                "POST",
                "/api/v1/platform/auth/login"
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        response,
                        new Object()
                )
        );

        verifyNoInteractions(
                rateLimitService,
                clientIpResolver
        );
    }

    @Test
    void shouldRejectExceededRateLimit() {

        var request = request(
                "POST",
                "/api/v1/platform/auth/login"
        );

        when(clientIpResolver.resolve(request))
                .thenReturn(CLIENT_IP);

        doThrow(
                new RateLimitExceededException(
                        Duration.ofSeconds(30)
                )
        ).when(rateLimitService)
                .enforce(
                        "PLATFORM_LOGIN_IP",
                        CLIENT_IP
                );

        assertThrows(
                RateLimitExceededException.class,
                () -> interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );
    }

    @Test
    void shouldFailClosedWhenRateLimitUnavailable() {

        var request = request(
                "POST",
                "/api/v1/platform/auth/login"
        );

        when(clientIpResolver.resolve(request))
                .thenReturn(CLIENT_IP);

        doThrow(
                new RateLimitUnavailableException()
        ).when(rateLimitService)
                .enforce(
                        "PLATFORM_LOGIN_IP",
                        CLIENT_IP
                );

        assertThrows(
                RateLimitUnavailableException.class,
                () -> interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        );
    }

    private MockHttpServletRequest request(
            String method,
            String path
    ) {

        var request =
                new MockHttpServletRequest(
                        method,
                        path
                );

        request.setDispatcherType(
                DispatcherType.REQUEST
        );

        return request;
    }

    public static class TestController {

        public void execute() {
        }
    }
}
