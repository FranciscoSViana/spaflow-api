package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.LoginRequest;
import com.spaflow.identity.adapter.in.web.dto.PlatformLoginRequest;
import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.shared.application.usecase.RateLimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.converter.StringHttpMessageConverter;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuthenticationIdentityRateLimitAdviceTest {

    private RateLimitService rateLimitService;

    private AuthenticationIdentityRateLimitAdvice advice;

    @BeforeEach
    void setUp() {

        rateLimitService =
                mock(RateLimitService.class);

        advice =
                new AuthenticationIdentityRateLimitAdvice(
                        rateLimitService
                );
    }

    @Test
    void shouldProtectTenantLogin() {

        var request = new LoginRequest(
                "ADMIN@EXAMPLE.COM",
                "test-password",
                UUID.randomUUID()
        );

        assertSame(
                request,
                apply(request)
        );

        verify(rateLimitService).enforce(
                "TENANT_LOGIN_IDENTITY",
                "admin@example.com"
        );

        verifyNoMoreInteractions(rateLimitService);
    }

    @Test
    void shouldProtectPlatformLogin() {

        var request = new PlatformLoginRequest(
                "OWNER@EXAMPLE.COM",
                "test-password"
        );

        assertSame(
                request,
                apply(request)
        );

        verify(rateLimitService).enforce(
                "PLATFORM_LOGIN_IDENTITY",
                "owner@example.com"
        );

        verifyNoMoreInteractions(rateLimitService);
    }

    @Test
    void shouldNormalizeWhitespaceAndCase() {

        var request = new PlatformLoginRequest(
                "  OWNER@EXAMPLE.COM  ",
                "test-password"
        );

        apply(request);

        verify(rateLimitService).enforce(
                "PLATFORM_LOGIN_IDENTITY",
                "owner@example.com"
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    void shouldIgnoreMissingIdentity(
            String email
    ) {

        var request = new PlatformLoginRequest(
                email,
                "test-password"
        );

        assertSame(
                request,
                apply(request)
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreOversizedIdentity() {

        var request = new PlatformLoginRequest(
                "a".repeat(255),
                "test-password"
        );

        apply(request);

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreUnsupportedBody() {

        Object body = new Object();

        assertSame(
                body,
                apply(body)
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldRejectExceededIdentityLimit() {

        var request = new PlatformLoginRequest(
                "owner@example.com",
                "test-password"
        );

        doThrow(
                new RateLimitExceededException(
                        Duration.ofMinutes(5)
                )
        ).when(rateLimitService).enforce(
                "PLATFORM_LOGIN_IDENTITY",
                "owner@example.com"
        );

        assertThrows(
                RateLimitExceededException.class,
                () -> apply(request)
        );
    }

    @Test
    void shouldFailClosedWhenRateLimitUnavailable() {

        var request = new LoginRequest(
                "admin@example.com",
                "test-password",
                UUID.randomUUID()
        );

        doThrow(
                new RateLimitUnavailableException()
        ).when(rateLimitService).enforce(
                "TENANT_LOGIN_IDENTITY",
                "admin@example.com"
        );

        assertThrows(
                RateLimitUnavailableException.class,
                () -> apply(request)
        );
    }

    @Test
    void shouldSupportTenantLoginRequest()
            throws Exception {

        var method = AuthController.class.getMethod(
                "login",
                LoginRequest.class,
                jakarta.servlet.http.HttpServletRequest.class
        );

        assertTrue(
                advice.supports(
                        new MethodParameter(method, 0),
                        LoginRequest.class,
                        StringHttpMessageConverter.class
                )
        );
    }

    @Test
    void shouldSupportPlatformLoginRequest()
            throws Exception {

        var method = PlatformAuthController.class.getMethod(
                "login",
                PlatformLoginRequest.class,
                jakarta.servlet.http.HttpServletRequest.class
        );

        assertTrue(
                advice.supports(
                        new MethodParameter(method, 0),
                        PlatformLoginRequest.class,
                        StringHttpMessageConverter.class
                )
        );
    }

    @Test
    void shouldNotSupportUnrelatedParameters()
            throws Exception {

        var method = PlatformAuthController.class.getMethod(
                "login",
                PlatformLoginRequest.class,
                jakarta.servlet.http.HttpServletRequest.class
        );

        assertFalse(
                advice.supports(
                        new MethodParameter(method, 1),
                        jakarta.servlet.http.HttpServletRequest.class,
                        StringHttpMessageConverter.class
                )
        );
    }

    private Object apply(Object body) {

        return advice.afterBodyRead(
                body,
                null,
                null,
                body.getClass(),
                StringHttpMessageConverter.class
        );
    }
}
