package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import com.spaflow.customer.domain.model.CustomerLinkSecuritySnapshot;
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

class IssueCustomerLinkAuthorizationApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private CustomerLinkAdministratorPort administrators;
    private CustomerLinkEligibilityPort eligibility;
    private CustomerLinkSecurityPort security;
    private CustomerAccountLinkRepositoryPort links;
    private CustomerAccountLinkAuthorizationPort authorizations;
    private CustomerLinkAuthorizationIssuerPort issuer;

    private IssueCustomerLinkAuthorizationApplicationService service;

    private CustomerLinkTokenHasher hasher;

    private UUID administratorId;
    private UUID userId;
    private UUID tenantId;
    private UUID customerId;

    private CustomerLinkSecuritySnapshot snapshot;

    @BeforeEach
    void setUp() {

        administrators =
                mock(CustomerLinkAdministratorPort.class);

        eligibility =
                mock(CustomerLinkEligibilityPort.class);

        security =
                mock(CustomerLinkSecurityPort.class);

        links =
                mock(CustomerAccountLinkRepositoryPort.class);

        authorizations =
                mock(CustomerAccountLinkAuthorizationPort.class);

        issuer =
                mock(CustomerLinkAuthorizationIssuerPort.class);

        hasher = new CustomerLinkTokenHasher();

        service =
                new IssueCustomerLinkAuthorizationApplicationService(
                        administrators,
                        eligibility,
                        security,
                        links,
                        authorizations,
                        issuer,
                        hasher,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        administratorId = UUID.randomUUID();
        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();

        snapshot = new CustomerLinkSecuritySnapshot(
                userId,
                tenantId,
                customerId,
                0,
                "a".repeat(64)
        );
    }

    @Test
    void shouldIssueAuthorizationWithHashedToken() {

        prepareValidContext();

        var result = service.issue(
                administratorId,
                tenantId,
                customerId,
                userId
        );

        assertTrue(
                result.authorizationToken()
                        .matches("[A-Za-z0-9_-]{43}")
        );

        assertEquals(
                NOW.plusSeconds(900),
                result.expiresAt()
        );

        var captor = ArgumentCaptor.forClass(
                CustomerAccountLinkAuthorization.class
        );

        verify(issuer).insert(
                captor.capture(),
                eq(snapshot),
                eq(administratorId)
        );

        var persisted = captor.getValue();

        assertEquals(
                result.authorizationId(),
                persisted.id()
        );

        assertEquals(
                hasher.hash(result.authorizationToken()),
                persisted.tokenHash()
        );

        assertEquals(
                CustomerAccountLinkProof.AUTHORIZED_REVIEW,
                persisted.proofType()
        );

        assertNotEquals(
                result.authorizationToken(),
                persisted.tokenHash()
        );

        verify(authorizations).revokeOutstanding(
                userId,
                tenantId,
                NOW
        );
    }

    @Test
    void shouldRejectUnauthorizedAdministrator() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(
                eligibility,
                security,
                links,
                authorizations,
                issuer
        );
    }

    @Test
    void shouldRejectSelfAuthorization() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.issue(
                        userId,
                        tenantId,
                        customerId,
                        userId
                )
        );

        verifyNoInteractions(
                administrators,
                issuer
        );
    }

    @Test
    void shouldRejectInactiveCustomerAccount() {

        allowAdministrator();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertRejected();

        verifyNoInteractions(
                security,
                authorizations,
                issuer
        );
    }

    @Test
    void shouldRejectCustomerFromAnotherTenant() {

        allowAdministrator();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(false);

        assertRejected();

        verifyNoInteractions(
                security,
                authorizations,
                issuer
        );
    }

    @Test
    void shouldRejectExistingUserTenantLink() {

        allowEligibleContext();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(
                Optional.of(
                        CustomerAccountLink.create(
                                userId,
                                tenantId,
                                UUID.randomUUID(),
                                NOW
                        )
                )
        );

        assertRejected();

        verifyNoInteractions(
                security,
                authorizations,
                issuer
        );
    }

    @Test
    void shouldRejectCustomerAlreadyLinkedToAnotherAccount() {

        allowEligibleContext();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(links.findByTenantIdAndCustomerId(
                tenantId,
                customerId
        )).thenReturn(
                Optional.of(
                        CustomerAccountLink.create(
                                UUID.randomUUID(),
                                tenantId,
                                customerId,
                                NOW
                        )
                )
        );

        assertRejected();

        verifyNoInteractions(
                security,
                authorizations,
                issuer
        );
    }

    @Test
    void shouldRejectUnavailableSecuritySnapshot() {

        allowEligibleContext();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(links.findByTenantIdAndCustomerId(
                tenantId,
                customerId
        )).thenReturn(Optional.empty());

        when(security.capture(
                userId,
                tenantId,
                customerId
        )).thenReturn(Optional.empty());

        assertRejected();

        verifyNoInteractions(
                authorizations,
                issuer
        );
    }

    @Test
    void shouldNotExposeRawTokenInToString() {

        prepareValidContext();

        var result = service.issue(
                administratorId,
                tenantId,
                customerId,
                userId
        );

        assertFalse(
                result.toString()
                        .contains(result.authorizationToken())
        );
    }

    @Test
    void shouldGenerateDifferentTokens() {

        prepareValidContext();

        var first = service.issue(
                administratorId,
                tenantId,
                customerId,
                userId
        );

        var second = service.issue(
                administratorId,
                tenantId,
                customerId,
                userId
        );

        assertNotEquals(
                first.authorizationToken(),
                second.authorizationToken()
        );
    }

    private void allowAdministrator() {

        when(administrators.canAuthorize(
                administratorId,
                tenantId
        )).thenReturn(true);
    }

    private void allowEligibleContext() {

        allowAdministrator();

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(true);
    }

    private void prepareValidContext() {

        allowEligibleContext();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(links.findByTenantIdAndCustomerId(
                tenantId,
                customerId
        )).thenReturn(Optional.empty());

        when(security.capture(
                userId,
                tenantId,
                customerId
        )).thenReturn(Optional.of(snapshot));
    }

    private void assertRejected() {

        assertThrows(
                InvalidCustomerLinkAuthorizationException.class,
                () -> service.issue(
                        administratorId,
                        tenantId,
                        customerId,
                        userId
                )
        );
    }
}
