package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.IssueCustomerLinkAuthorizationUseCase;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerLinkRequest;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerLinkRequestApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerLinkRequestRepositoryPort requests;
    private CustomerLinkTenantPort tenants;
    private CustomerLinkEligibilityPort eligibility;
    private CustomerLinkAdministratorPort administrators;
    private CustomerAccountLinkRepositoryPort links;
    private IssueCustomerLinkAuthorizationUseCase issuer;

    private CustomerLinkRequestApplicationService service;

    private UUID userId;
    private UUID tenantId;
    private UUID administratorId;
    private UUID customerId;

    @BeforeEach
    void setUp() {

        requests = mock(CustomerLinkRequestRepositoryPort.class);
        tenants = mock(CustomerLinkTenantPort.class);
        eligibility = mock(CustomerLinkEligibilityPort.class);
        administrators = mock(CustomerLinkAdministratorPort.class);
        links = mock(CustomerAccountLinkRepositoryPort.class);
        issuer = mock(IssueCustomerLinkAuthorizationUseCase.class);

        service = new CustomerLinkRequestApplicationService(
                requests,
                tenants,
                eligibility,
                administrators,
                links,
                issuer,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        administratorId = UUID.randomUUID();
        customerId = UUID.randomUUID();
    }

    @Test
    void shouldCreateRequestForEligibleSpa() {

        prepareEligibleCustomer();

        var result = service.request(
                userId,
                "spa-da-lu"
        );

        assertEquals(tenantId, result.tenantId());

        assertEquals(
                CustomerLinkRequestStatus.PENDING,
                result.status()
        );

        assertEquals(
                NOW.plusSeconds(86400),
                result.expiresAt()
        );

        var captor = ArgumentCaptor.forClass(
                CustomerLinkRequest.class
        );

        verify(requests).insert(captor.capture());

        assertEquals(
                userId,
                captor.getValue().userId()
        );

        verifyNoInteractions(issuer);
    }

    @Test
    void shouldReturnExistingPendingRequest() {

        prepareEligibleCustomer();

        var existing = pendingRequest();

        when(requests.findPending(
                userId,
                tenantId,
                NOW
        )).thenReturn(Optional.of(existing));

        var result = service.request(
                userId,
                "spa-da-lu"
        );

        assertEquals(
                existing.id(),
                result.requestId()
        );

        verify(requests, never()).insert(any());
    }

    @Test
    void shouldRejectInactiveAccount() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.request(userId, "spa-da-lu")
        );

        verifyNoInteractions(
                tenants,
                links,
                requests,
                issuer
        );
    }

    @Test
    void shouldRejectInvalidSlug() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.request(userId, "../invalid")
        );

        verifyNoInteractions(
                eligibility,
                tenants,
                requests
        );
    }

    @Test
    void shouldRejectUnavailableSpa() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(tenants.findEligibleTenantBySlug("spa-da-lu"))
                .thenReturn(Optional.empty());

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.request(userId, "spa-da-lu")
        );

        verifyNoInteractions(requests, issuer);
    }

    @Test
    void shouldRejectAlreadyLinkedSpa() {

        prepareEligibleCustomer();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(
                Optional.of(
                        CustomerAccountLink.create(
                                userId,
                                tenantId,
                                customerId,
                                NOW
                        )
                )
        );

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.request(userId, "spa-da-lu")
        );

        verifyNoInteractions(requests, issuer);
    }

    @Test
    void shouldFindOwnedRequest() {

        var request = pendingRequest();

        when(requests.findOwned(
                userId,
                request.id()
        )).thenReturn(Optional.of(request));

        var result = service.find(
                userId,
                request.id()
        );

        assertEquals(
                request.id(),
                result.requestId()
        );
    }

    @Test
    void shouldRejectRequestOwnedByAnotherUser() {

        UUID requestId = UUID.randomUUID();

        when(requests.findOwned(
                userId,
                requestId
        )).thenReturn(Optional.empty());

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.find(userId, requestId)
        );
    }

    @Test
    void shouldApproveRequestAndIssueAuthorization() {

        allowAdministrator();

        var request = pendingRequest();

        when(requests.findForUpdate(
                tenantId,
                request.id()
        )).thenReturn(Optional.of(request));

        var authorization =
                new IssuedCustomerLinkAuthorization(
                        UUID.randomUUID(),
                        "A".repeat(43),
                        NOW.plusSeconds(900)
                );

        when(issuer.issue(
                administratorId,
                tenantId,
                customerId,
                userId
        )).thenReturn(authorization);

        when(requests.approve(
                tenantId,
                request.id(),
                administratorId,
                authorization.authorizationId(),
                NOW
        )).thenReturn(true);

        var result = service.approve(
                administratorId,
                tenantId,
                request.id(),
                customerId
        );

        assertEquals(authorization, result);

        verify(issuer).issue(
                administratorId,
                tenantId,
                customerId,
                userId
        );
    }

    @Test
    void shouldRejectUnauthorizedAdministrator() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(false);

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.approve(
                        administratorId,
                        tenantId,
                        UUID.randomUUID(),
                        customerId
                )
        );

        verifyNoInteractions(requests, issuer);
    }

    @Test
    void shouldRejectRequestFromAnotherTenant() {

        allowAdministrator();

        UUID requestId = UUID.randomUUID();

        when(requests.findForUpdate(
                tenantId,
                requestId
        )).thenReturn(Optional.empty());

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.approve(
                        administratorId,
                        tenantId,
                        requestId,
                        customerId
                )
        );

        verifyNoInteractions(issuer);
    }

    @Test
    void shouldRejectExpiredRequest() {

        allowAdministrator();

        var request = CustomerLinkRequest.create(
                userId,
                tenantId,
                NOW.minusSeconds(86400),
                NOW
        );

        when(requests.findForUpdate(
                tenantId,
                request.id()
        )).thenReturn(Optional.of(request));

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.approve(
                        administratorId,
                        tenantId,
                        request.id(),
                        customerId
                )
        );

        verifyNoInteractions(issuer);
    }

    @Test
    void shouldRejectPendingRequest() {

        allowAdministrator();

        UUID requestId = UUID.randomUUID();

        when(requests.reject(
                tenantId,
                requestId,
                administratorId,
                NOW
        )).thenReturn(true);

        assertDoesNotThrow(
                () -> service.reject(
                        administratorId,
                        tenantId,
                        requestId
                )
        );

        verifyNoInteractions(issuer);
    }

    @Test
    void shouldCancelOwnedRequest() {

        UUID requestId = UUID.randomUUID();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(requests.cancel(
                userId,
                requestId
        )).thenReturn(true);

        assertDoesNotThrow(
                () -> service.cancel(
                        userId,
                        requestId
                )
        );
    }

    @Test
    void shouldRejectCancellationOfUnownedRequest() {

        UUID requestId = UUID.randomUUID();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(requests.cancel(
                userId,
                requestId
        )).thenReturn(false);

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.cancel(
                        userId,
                        requestId
                )
        );
    }

    private CustomerLinkRequest pendingRequest() {

        return CustomerLinkRequest.create(
                userId,
                tenantId,
                NOW.minusSeconds(60),
                NOW.plusSeconds(3600)
        );
    }

    private void prepareEligibleCustomer() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(tenants.findEligibleTenantBySlug("spa-da-lu"))
                .thenReturn(Optional.of(tenantId));

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(requests.findPending(
                userId,
                tenantId,
                NOW
        )).thenReturn(Optional.empty());
    }

    private void allowAdministrator() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(true);
    }
}
