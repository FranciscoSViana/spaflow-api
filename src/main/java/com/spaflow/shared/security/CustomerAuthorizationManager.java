package com.spaflow.shared.security;

import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
public class CustomerAuthorizationManager
        implements AuthorizationManager<RequestAuthorizationContext> {

    private final CustomerAuthorizationService authorizationService;

    public CustomerAuthorizationManager(
            CustomerAuthorizationService authorizationService
    ) {

        this.authorizationService = authorizationService;
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context
    ) {

        Authentication current = authentication.get();

        boolean authorized =
                current != null
                        && current.isAuthenticated()
                        && authorizationService.canAccess(current);

        return new AuthorizationDecision(authorized);
    }
}
