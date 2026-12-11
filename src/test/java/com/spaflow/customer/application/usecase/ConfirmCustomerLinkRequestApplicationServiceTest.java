package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.out.CustomerLinkConfirmationPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class ConfirmCustomerLinkRequestApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerLinkEligibilityPort eligibility;
    private CustomerLinkConfirmationPort confirmations;
    private CustomerAccountLinkProcessor processor;

    private ConfirmCustomerLinkRequestApplicationService service;

    private UUID userId;
    private UUID tenantId;
    private UUID customerId;
    private UUID requestId;

    private CustomerAccountLinkAuthorization authorization;
    private CustomerAccountLink link;

    @BeforeEach
    void setUp() {

        eligibility =
                mock(CustomerLinkEligibilityPort.class);

        confirmations =
                mock(CustomerLinkConfirmationPort.class);

        processor =
                mock(CustomerAccountLinkProcessor.class);

        service =
                new ConfirmCustomerLinkRequestApplicationService(
                        eligibility,
                        confirmations,
                        processor,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        requestId = UUID.randomUUID();

        authorization =
                new CustomerAccountLinkAuthorization(
                        UUID.randomUUID(),
                        userId,
                        tenantId,
                        customerId,
                        "a".repeat(64),
                        CustomerAccountLinkProof.AUTHORIZED_REVIEW,
                        NOW.minusSeconds(60),
                        NOW.plusSeconds(900),
                        null,
                        null
                );

        link = CustomerAccountLink.create(
                userId,
                tenantId,
                customerId,
                NOW
        );
    }

    @Test
    void shouldConfirmApprovedRequest() {

        prepareApprovedRequest();

        when(processor.process(
                userId,
                authorization
        )).thenReturn(link);

        when(confirmations.confirm(
                userId,
                requestId,
                authorization.id(),
                NOW
        )).thenReturn(true);

        assertEquals(
                link,
                service.confirm(userId, requestId)
        );

        var order = inOrder(
                eligibility,
                confirmations,
                processor
        );

        order.verify(eligibility)
                .lockActiveAccount(userId);

        order.verify(confirmations)
                .lockAuthorization(userId, requestId);

        order.verify(processor)
                .process(userId, authorization);

        order.verify(confirmations)
                .confirm(
                        userId,
                        requestId,
                        authorization.id(),
                        NOW
                );
    }

    @Test
    void shouldRejectNullUser() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.confirm(null, requestId)
        );

        verifyNoInteractions(
                eligibility,
                confirmations,
                processor
        );
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.confirm(userId, null)
        );

        verifyNoInteractions(
                eligibility,
                confirmations,
                processor
        );
    }

    @Test
    void shouldRejectInactiveAccount() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertRejected();

        verifyNoInteractions(
                confirmations,
                processor
        );
    }

    @Test
    void shouldRejectUnapprovedOrUnownedRequest() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(confirmations.lockAuthorization(
                userId,
                requestId
        )).thenReturn(Optional.empty());

        assertRejected();

        verifyNoInteractions(processor);
    }

    @Test
    void shouldRejectInvalidAuthorization() {

        prepareApprovedRequest();

        when(processor.process(
                userId,
                authorization
        )).thenThrow(
                new InvalidCustomerLinkAuthorizationException()
        );

        assertRejected();

        verify(confirmations, never())
                .confirm(any(), any(), any(), any());
    }

    @Test
    void shouldRejectFailedConfirmationUpdate() {

        prepareApprovedRequest();

        when(processor.process(
                userId,
                authorization
        )).thenReturn(link);

        when(confirmations.confirm(
                userId,
                requestId,
                authorization.id(),
                NOW
        )).thenReturn(false);

        assertRejected();
    }

    private void prepareApprovedRequest() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(confirmations.lockAuthorization(
                userId,
                requestId
        )).thenReturn(Optional.of(authorization));
    }

    private void assertRejected() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.confirm(userId, requestId)
        );
    }
}
