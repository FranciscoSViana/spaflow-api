package com.spaflow.booking.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerMapping;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerBookingRateLimitInterceptorTest {

    private RateLimitService rateLimit;

    private CustomerBookingRateLimitInterceptor interceptor;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    private UUID userId;

    @BeforeEach
    void setUp() {

        SecurityContextHolder.clearContext();

        rateLimit = mock(RateLimitService.class);

        interceptor =
                new CustomerBookingRateLimitInterceptor(
                        rateLimit
                );

        userId = UUID.randomUUID();

        request = new MockHttpServletRequest(
                "POST",
                "/api/v1/customer/spas/spa-da-lu/bookings"
        );

        request.setDispatcherType(
                DispatcherType.REQUEST
        );

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                CustomerBookingRateLimitInterceptor.ENDPOINT
        );

        response = new MockHttpServletResponse();
    }

    @AfterEach
    void tearDown() {

        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldEnforceRateLimitByCustomerIdentity() {

        authenticate(
                userId.toString(),
                "CUSTOMER"
        );

        assertTrue(execute());

        verify(rateLimit).enforce(
                CustomerBookingRateLimitInterceptor.POLICY,
                userId.toString()
        );
    }

    @Test
    void shouldShareLimitAcrossDifferentSpas() {

        authenticate(
                userId.toString(),
                "CUSTOMER"
        );

        assertTrue(execute());

        request.setRequestURI(
                "/api/v1/customer/spas/outro-spa/bookings"
        );

        assertTrue(execute());

        verify(rateLimit, times(2)).enforce(
                CustomerBookingRateLimitInterceptor.POLICY,
                userId.toString()
        );
    }

    @Test
    void shouldUseIndependentLimitsForDifferentCustomers() {

        authenticate(
                userId.toString(),
                "CUSTOMER"
        );

        assertTrue(execute());

        UUID anotherUserId = UUID.randomUUID();

        authenticate(
                anotherUserId.toString(),
                "CUSTOMER"
        );

        assertTrue(execute());

        verify(rateLimit).enforce(
                CustomerBookingRateLimitInterceptor.POLICY,
                userId.toString()
        );

        verify(rateLimit).enforce(
                CustomerBookingRateLimitInterceptor.POLICY,
                anotherUserId.toString()
        );
    }

    @Test
    void shouldRejectAnonymousRequest() {

        assertThrows(
                AccessDeniedException.class,
                this::execute
        );

        verifyNoInteractions(rateLimit);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "PLATFORM",
            "TENANT",
            "UNKNOWN"
    })
    void shouldRejectOtherAuthenticationContexts(
            String context
    ) {

        authenticate(
                userId.toString(),
                context
        );

        assertThrows(
                AccessDeniedException.class,
                this::execute
        );

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldRejectInvalidSubject() {

        authenticate(
                "invalid-user",
                "CUSTOMER"
        );

        assertThrows(
                AccessDeniedException.class,
                this::execute
        );

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldIgnoreGetRequests() {

        request.setMethod("GET");

        assertTrue(execute());

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldIgnoreUnrelatedEndpoints() {

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                "/api/v1/customer/link-requests"
        );

        assertTrue(execute());

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldIgnoreErrorDispatch() {

        request.setDispatcherType(
                DispatcherType.ERROR
        );

        assertTrue(execute());

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldIgnoreAsyncDispatch() {

        request.setDispatcherType(
                DispatcherType.ASYNC
        );

        assertTrue(execute());

        verifyNoInteractions(rateLimit);
    }

    @Test
    void shouldPropagateRateLimitFailure() {

        authenticate(
                userId.toString(),
                "CUSTOMER"
        );

        RuntimeException failure =
                new IllegalStateException(
                        "Rate limit failure"
                );

        doThrow(failure)
                .when(rateLimit)
                .enforce(
                        CustomerBookingRateLimitInterceptor.POLICY,
                        userId.toString()
                );

        var thrown = assertThrows(
                RuntimeException.class,
                this::execute
        );

        assertSame(failure, thrown);
    }

    private boolean execute() {

        return interceptor.preHandle(
                request,
                response,
                new Object()
        );
    }

    private void authenticate(
            String subject,
            String context
    ) {

        Instant now = Instant.now();

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .claim("context", context)
                .claim("role", context)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .build();

        var authentication =
                new JwtAuthenticationToken(
                        jwt,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_" + context
                                )
                        )
                );

        SecurityContextHolder
                .getContext()
                .setAuthentication(authentication);
    }
}
