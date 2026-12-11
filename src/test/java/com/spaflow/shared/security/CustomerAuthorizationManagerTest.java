package com.spaflow.shared.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class CustomerAuthorizationManagerTest {

    private CustomerAuthorizationService authorizationService;

    private CustomerAuthorizationManager manager;

    private Authentication authentication;

    private RequestAuthorizationContext requestContext;

    @BeforeEach
    void setUp() {

        authorizationService =
                mock(CustomerAuthorizationService.class);

        authentication =
                mock(Authentication.class);

        manager = new CustomerAuthorizationManager(
                authorizationService
        );

        requestContext =
                new RequestAuthorizationContext(
                        new MockHttpServletRequest()
                );
    }

    @Test
    void shouldAuthorizeEligibleCustomer() {

        when(authentication.isAuthenticated())
                .thenReturn(true);

        when(authorizationService.canAccess(authentication))
                .thenReturn(true);

        assertTrue(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );

        verify(authorizationService)
                .canAccess(authentication);
    }

    @Test
    void shouldRejectIneligibleCustomer() {

        when(authentication.isAuthenticated())
                .thenReturn(true);

        when(authorizationService.canAccess(authentication))
                .thenReturn(false);

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );
    }

    @Test
    void shouldRejectUnauthenticatedIdentity() {

        when(authentication.isAuthenticated())
                .thenReturn(false);

        assertFalse(
                manager.authorize(
                        () -> authentication,
                        requestContext
                ).isGranted()
        );

        verifyNoInteractions(authorizationService);
    }

    @Test
    void shouldRejectMissingAuthentication() {

        assertFalse(
                manager.authorize(
                        () -> null,
                        requestContext
                ).isGranted()
        );

        verifyNoInteractions(authorizationService);
    }
}
