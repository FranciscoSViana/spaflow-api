package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.out.*;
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

class LinkCustomerAccountApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String TOKEN = "A".repeat(43);

    private CustomerAccountLinkAuthorizationPort authorizations;
    private CustomerAccountLinkRepositoryPort links;
    private CustomerAccountLinkAuditPort audit;
    private CustomerLinkEligibilityPort eligibility;
    private CustomerLinkSecurityPort security;

    private LinkCustomerAccountApplicationService service;

    private UUID userId;
    private UUID tenantId;
    private UUID customerId;

    private String tokenHash;

    private CustomerAccountLinkAuthorization authorization;

    @BeforeEach
    void setUp() {

        authorizations =
                mock(CustomerAccountLinkAuthorizationPort.class);

        links =
                mock(CustomerAccountLinkRepositoryPort.class);

        audit =
                mock(CustomerAccountLinkAuditPort.class);

        eligibility =
                mock(CustomerLinkEligibilityPort.class);

        security =
                mock(CustomerLinkSecurityPort.class);

        var hasher = new CustomerLinkTokenHasher();

        tokenHash = hasher.hash(TOKEN);

        service = new LinkCustomerAccountApplicationService(
                authorizations,
                links,
                audit,
                eligibility,
                security,
                hasher,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        authorization = new CustomerAccountLinkAuthorization(
                UUID.randomUUID(),
                userId,
                tenantId,
                customerId,
                tokenHash,
                CustomerAccountLinkProof.AUTHORIZED_REVIEW,
                NOW.minusSeconds(60),
                NOW.plusSeconds(300),
                null,
                null
        );
    }

    @Test
    void shouldCreateLinkConsumeAuthorizationAndAudit() {

        prepareValidAuthorization();

        when(links.insertIfAbsent(any()))
                .thenReturn(true);

        when(authorizations.consume(
                authorization.id(),
                userId,
                NOW
        )).thenReturn(true);

        var result = service.link(userId, TOKEN);

        assertEquals(userId, result.userId());
        assertEquals(tenantId, result.tenantId());
        assertEquals(customerId, result.customerId());

        verify(links).insertIfAbsent(result);

        verify(authorizations).consume(
                authorization.id(),
                userId,
                NOW
        );

        verify(audit).append(
                argThat(event ->
                        event.userId().equals(userId)
                                && event.tenantId().equals(tenantId)
                                && event.customerId().equals(customerId)
                )
        );
    }

    @Test
    void shouldRejectInvalidTokenFormat() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.link(userId, "invalid")
        );

        verifyNoInteractions(
                eligibility,
                authorizations,
                links,
                audit,
                security
        );
    }

    @Test
    void shouldRejectInactiveAccount() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.link(userId, TOKEN)
        );

        verifyNoInteractions(
                authorizations,
                links,
                audit,
                security
        );
    }

    @Test
    void shouldRejectUnknownAuthorization() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(authorizations.findForUpdate(
                userId,
                tokenHash
        )).thenReturn(Optional.empty());

        assertRejected();

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectAuthorizationOwnedByAnotherUser() {

        UUID otherUser = UUID.randomUUID();

        when(eligibility.lockActiveAccount(otherUser))
                .thenReturn(true);

        when(authorizations.findForUpdate(
                otherUser,
                tokenHash
        )).thenReturn(Optional.of(authorization));

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.link(otherUser, TOKEN)
        );

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectExpiredAuthorization() {

        var expired = new CustomerAccountLinkAuthorization(
                authorization.id(),
                userId,
                tenantId,
                customerId,
                tokenHash,
                authorization.proofType(),
                NOW.minusSeconds(600),
                NOW,
                null,
                null
        );

        prepareAuthorization(expired);

        assertRejected();

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectConsumedAuthorization() {

        var consumed = new CustomerAccountLinkAuthorization(
                authorization.id(),
                userId,
                tenantId,
                customerId,
                tokenHash,
                authorization.proofType(),
                authorization.createdAt(),
                authorization.expiresAt(),
                NOW.minusSeconds(10),
                null
        );

        prepareAuthorization(consumed);

        assertRejected();

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectRevokedAuthorization() {

        var revoked = new CustomerAccountLinkAuthorization(
                authorization.id(),
                userId,
                tenantId,
                customerId,
                tokenHash,
                authorization.proofType(),
                authorization.createdAt(),
                authorization.expiresAt(),
                null,
                NOW.minusSeconds(10)
        );

        prepareAuthorization(revoked);

        assertRejected();

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectIneligibleCustomer() {

        prepareAuthorization(authorization);

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(links, audit, security);
    }

    @Test
    void shouldRejectChangedSecuritySnapshot() {

        prepareAuthorization(authorization);

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(true);

        when(security.matchesCurrentState(
                authorization.id(),
                userId
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(links, audit);

        verify(authorizations, never())
                .consume(any(), any(), any());
    }

    @Test
    void shouldReturnExistingMatchingLink() {

        prepareValidAuthorization();

        var existing = CustomerAccountLink.create(
                userId,
                tenantId,
                customerId,
                NOW.minusSeconds(300)
        );

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.of(existing));

        when(authorizations.consume(
                authorization.id(),
                userId,
                NOW
        )).thenReturn(true);

        assertEquals(
                existing,
                service.link(userId, TOKEN)
        );

        verify(links, never()).insertIfAbsent(any());

        verifyNoInteractions(audit);
    }

    @Test
    void shouldRejectReplacementOfExistingLink() {

        prepareValidAuthorization();

        var existing = CustomerAccountLink.create(
                userId,
                tenantId,
                UUID.randomUUID(),
                NOW.minusSeconds(300)
        );

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.of(existing));

        assertRejected();

        verify(links, never()).insertIfAbsent(any());

        verifyNoInteractions(audit);
    }

    @Test
    void shouldRejectConcurrentLinkConflict() {

        prepareValidAuthorization();

        when(links.insertIfAbsent(any()))
                .thenReturn(false);

        assertRejected();

        verify(authorizations, never())
                .consume(any(), any(), any());

        verifyNoInteractions(audit);
    }

    @Test
    void shouldRejectFailedAuthorizationConsumption() {

        prepareValidAuthorization();

        when(links.insertIfAbsent(any()))
                .thenReturn(true);

        when(authorizations.consume(
                authorization.id(),
                userId,
                NOW
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(audit);
    }

    private void prepareAuthorization(
            CustomerAccountLinkAuthorization value
    ) {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(authorizations.findForUpdate(
                userId,
                tokenHash
        )).thenReturn(Optional.of(value));
    }

    private void prepareValidAuthorization() {

        prepareAuthorization(authorization);

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(true);

        when(security.matchesCurrentState(
                authorization.id(),
                userId
        )).thenReturn(true);

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());
    }

    private void assertRejected() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.link(userId, TOKEN)
        );
    }
}
