package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetails;
import com.spaflow.customer.application.dto.CustomerLinkRequestState;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.out.CustomerLinkRequestDetailsPort;
import com.spaflow.customer.domain.model.CustomerLinkRequestStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class FindCustomerLinkRequestDetailsApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerLinkRequestDetailsPort details;

    private FindCustomerLinkRequestDetailsApplicationService service;

    private UUID userId;

    private UUID requestId;

    @BeforeEach
    void setUp() {

        details = mock(
                CustomerLinkRequestDetailsPort.class
        );

        service =
                new FindCustomerLinkRequestDetailsApplicationService(
                        details,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        userId = UUID.randomUUID();

        requestId = UUID.randomUUID();
    }

    @Test
    void shouldReturnOwnedRequest() {

        UUID tenantId = UUID.randomUUID();

        var result = new CustomerLinkRequestDetails(
                requestId,
                tenantId,
                CustomerLinkRequestStatus.APPROVED,
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600),
                NOW.minusSeconds(60),
                null,
                NOW.plusSeconds(900),
                null,
                null,
                false
        );

        when(details.findOwned(
                userId,
                requestId
        )).thenReturn(Optional.of(result));

        var view = service.find(
                userId,
                requestId
        );

        assertEquals(requestId, view.requestId());

        assertEquals(tenantId, view.tenantId());

        assertEquals(
                CustomerLinkRequestState.APPROVED,
                view.status()
        );

        assertTrue(view.canConfirm());

        verify(details).findOwned(
                userId,
                requestId
        );
    }

    @Test
    void shouldRejectMissingOrUnownedRequest() {

        when(details.findOwned(
                userId,
                requestId
        )).thenReturn(Optional.empty());

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.find(userId, requestId)
        );
    }

    @Test
    void shouldRejectNullUser() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.find(null, requestId)
        );

        verifyNoInteractions(details);
    }

    @Test
    void shouldRejectNullRequest() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.find(userId, null)
        );

        verifyNoInteractions(details);
    }
}
