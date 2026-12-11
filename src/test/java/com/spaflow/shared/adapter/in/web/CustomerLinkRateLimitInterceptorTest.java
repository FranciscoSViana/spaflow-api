package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.servlet.HandlerMapping;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerLinkRateLimitInterceptorTest {

    private RateLimitService rateLimitService;

    private CustomerLinkRateLimitInterceptor interceptor;

    private UUID userId;

    @BeforeEach
    void setUp() {

        SecurityContextHolder.clearContext();

        rateLimitService = mock(RateLimitService.class);

        interceptor =
                new CustomerLinkRateLimitInterceptor(
                        rateLimitService
                );

        userId = UUID.randomUUID();
    }

    @AfterEach
    void tearDown() {

        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/v1/customer/link-requests, CUSTOMER_LINK_REQUEST",
            "POST, /api/v1/customer/link-requests/{requestId}/confirm, CUSTOMER_LINK_CONFIRM",
            "DELETE, /api/v1/customer/link-requests/{requestId}, CUSTOMER_LINK_CANCEL",
            "POST, /api/v1/customers/link-requests/{requestId}/approve, CUSTOMER_LINK_REVIEW",
            "POST, /api/v1/customers/link-requests/{requestId}/reject, CUSTOMER_LINK_REVIEW"
    })
    void shouldEnforceExpectedPolicy(
            String method,
            String pattern,
            String policy
    ) {

        authenticate(userId.toString());

        var request = request(method, pattern);

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verify(rateLimitService).enforce(
                policy,
                userId.toString()
        );

        verifyNoMoreInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreReadOperation() {

        var request = request(
                "GET",
                "/api/v1/customer/link-requests/{requestId}"
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldRejectUnauthenticatedMutation() {

        var request = request(
                "POST",
                "/api/v1/customer/link-requests"
        );

        assertThrows(
                AccessDeniedException.class,
                () -> interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldRejectInvalidUserIdentifier() {

        authenticate("invalid-user");

        var request = request(
                "POST",
                "/api/v1/customer/link-requests"
        );

        assertThrows(
                AccessDeniedException.class,
                () -> interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreErrorDispatch() {

        var request = request(
                "POST",
                "/api/v1/customer/link-requests"
        );

        request.setDispatcherType(
                DispatcherType.ERROR
        );

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreMissingMappingPattern() {

        var request = new MockHttpServletRequest();

        request.setMethod("POST");

        assertTrue(
                interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldPropagateRateLimitFailure() {

        authenticate(userId.toString());

        var failure =
                new IllegalStateException(
                        "Rate limiting unavailable"
                );

        doThrow(failure)
                .when(rateLimitService)
                .enforce(
                        "CUSTOMER_LINK_REQUEST",
                        userId.toString()
                );

        var request = request(
                "POST",
                "/api/v1/customer/link-requests"
        );

        var thrown = assertThrows(
                IllegalStateException.class,
                () -> interceptor.preHandle(
                        request,
                        new MockHttpServletResponse(),
                        new Object()
                )
        );

        assertSame(failure, thrown);
    }

    private void authenticate(String subject) {

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .build();

        var authentication =
                new JwtAuthenticationToken(
                        jwt,
                        List.of()
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    private MockHttpServletRequest request(
            String method,
            String pattern
    ) {

        var request = new MockHttpServletRequest();

        request.setMethod(method);

        request.setDispatcherType(
                DispatcherType.REQUEST
        );

        request.setAttribute(
                HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE,
                pattern
        );

        return request;
    }
}
