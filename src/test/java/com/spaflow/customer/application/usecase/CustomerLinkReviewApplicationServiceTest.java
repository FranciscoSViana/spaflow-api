package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.CustomerLinkRequestUseCase;
import com.spaflow.customer.application.port.out.CustomerLinkAdministratorPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.application.port.out.CustomerLinkReviewQueryPort;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CustomerLinkReviewApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerLinkAdministratorPort administrators;
    private CustomerLinkReviewQueryPort queries;
    private CustomerLinkEligibilityPort eligibility;
    private CustomerLinkRequestUseCase requests;

    private CustomerLinkReviewApplicationService service;

    private UUID administratorId;
    private UUID userId;
    private UUID tenantId;
    private UUID requestId;
    private UUID customerId;

    @BeforeEach
    void setUp() {

        administrators =
                mock(CustomerLinkAdministratorPort.class);

        queries =
                mock(CustomerLinkReviewQueryPort.class);

        eligibility =
                mock(CustomerLinkEligibilityPort.class);

        requests =
                mock(CustomerLinkRequestUseCase.class);

        service =
                new CustomerLinkReviewApplicationService(
                        administrators,
                        queries,
                        eligibility,
                        requests
                );

        administratorId = UUID.randomUUID();
        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        requestId = UUID.randomUUID();
        customerId = UUID.randomUUID();
    }

    @Test
    void shouldLockAccountBeforeApprovingRequest() {

        prepareReviewContext();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(requests.approve(
                administratorId,
                tenantId,
                requestId,
                customerId
        )).thenReturn(
                new IssuedCustomerLinkAuthorization(
                        UUID.randomUUID(),
                        "A".repeat(43),
                        NOW.plusSeconds(900)
                )
        );

        var view = new CustomerLinkRequestView(
                requestId,
                tenantId,
                CustomerLinkRequestStatus.APPROVED,
                NOW.minusSeconds(60),
                NOW.plusSeconds(3600),
                NOW
        );

        when(requests.find(
                userId,
                requestId
        )).thenReturn(view);

        assertEquals(
                view,
                service.approve(
                        administratorId,
                        tenantId,
                        requestId,
                        customerId
                )
        );

        var order = inOrder(
                administrators,
                queries,
                eligibility,
                requests
        );

        order.verify(administrators)
                .canAuthorize(
                        administratorId,
                        tenantId
                );

        order.verify(queries)
                .findRequestOwner(
                        tenantId,
                        requestId
                );

        order.verify(eligibility)
                .lockActiveAccount(userId);

        order.verify(requests)
                .approve(
                        administratorId,
                        tenantId,
                        requestId,
                        customerId
                );

        order.verify(requests)
                .find(userId, requestId);
    }

    @Test
    void shouldRejectUnauthorizedAdministrator() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(
                queries,
                eligibility,
                requests
        );
    }

    @Test
    void shouldRejectRequestFromAnotherTenant() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(true);

        when(queries.findRequestOwner(
                tenantId,
                requestId
        )).thenReturn(Optional.empty());

        assertRejected();

        verifyNoInteractions(
                eligibility,
                requests
        );
    }

    @Test
    void shouldRejectInactiveCustomerAccount() {

        prepareReviewContext();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertRejected();

        verifyNoInteractions(requests);
    }

    @Test
    void shouldRejectSelfApproval() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(true);

        when(queries.findRequestOwner(
                tenantId,
                requestId
        )).thenReturn(Optional.of(administratorId));

        assertRejected();

        verifyNoInteractions(
                eligibility,
                requests
        );
    }

    @Test
    void shouldRejectRequestWithoutIssuingAuthorization() {

        prepareReviewContext();

        service.reject(
                administratorId,
                tenantId,
                requestId
        );

        verify(requests).reject(
                administratorId,
                tenantId,
                requestId
        );

        verify(requests, never())
                .approve(any(), any(), any(), any());
    }

    private void prepareReviewContext() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(true);

        when(queries.findRequestOwner(
                tenantId,
                requestId
        )).thenReturn(Optional.of(userId));
    }

    private void assertRejected() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.approve(
                        administratorId,
                        tenantId,
                        requestId,
                        customerId
                )
        );
    }
}
