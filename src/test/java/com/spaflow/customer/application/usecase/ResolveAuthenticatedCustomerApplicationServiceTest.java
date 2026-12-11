package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.CustomerRelationshipRequiredException;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.out.CustomerAccountLinkAuditPort;
import com.spaflow.customer.application.port.out.CustomerAccountLinkRepositoryPort;
import com.spaflow.customer.application.port.out.CustomerContactConflictPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.domain.model.Customer;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerAccountLinkAudit;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.security.access.AccessDeniedException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResolveAuthenticatedCustomerApplicationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private static final String EMAIL =
            "customer@spaflow.test";

    private static final String PHONE =
            "+5511999999999";

    private static final String FULL_NAME =
            "Cliente SpaFlow";

    private CustomerLinkEligibilityPort eligibility;

    private UserRepositoryPort users;

    private CustomerAccountLinkRepositoryPort links;

    private CustomerAccountLinkAuditPort audit;

    private CustomerContactConflictPort conflicts;

    private ManageCustomersUseCase customers;

    private ResolveAuthenticatedCustomerApplicationService service;

    private UUID userId;

    private UUID tenantId;

    private UUID customerId;

    private User user;

    @BeforeEach
    void setUp() {

        eligibility =
                mock(CustomerLinkEligibilityPort.class);

        users = mock(UserRepositoryPort.class);

        links =
                mock(CustomerAccountLinkRepositoryPort.class);

        audit =
                mock(CustomerAccountLinkAuditPort.class);

        conflicts =
                mock(CustomerContactConflictPort.class);

        customers = mock(ManageCustomersUseCase.class);

        service =
                new ResolveAuthenticatedCustomerApplicationService(
                        eligibility,
                        users,
                        links,
                        audit,
                        conflicts,
                        customers,
                        Clock.fixed(NOW, ZoneOffset.UTC)
                );

        userId = UUID.randomUUID();

        tenantId = UUID.randomUUID();

        customerId = UUID.randomUUID();

        user = new User(
                userId,
                EMAIL,
                "encoded-password",
                FULL_NAME,
                UserStatus.ACTIVE,
                NOW,
                NOW,
                NOW
        );
    }

    @Test
    void shouldReuseExistingRelationship() {

        prepareActiveAccount();

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        NOW
                );

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.of(link));

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(true);

        UUID result = service.resolve(
                userId,
                tenantId,
                null
        );

        assertEquals(customerId, result);

        verifyNoInteractions(
                customers,
                conflicts,
                audit
        );

        verify(links, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldRejectInactiveCustomerAccount() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(
                users,
                links,
                conflicts,
                customers,
                audit
        );
    }

    @Test
    void shouldRejectMissingGlobalUser() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(users.findById(userId))
                .thenReturn(Optional.empty());

        assertThrows(
                AccessDeniedException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(
                links,
                customers,
                audit
        );
    }

    @Test
    void shouldRejectUnverifiedGlobalUser() {

        User unverified = new User(
                userId,
                EMAIL,
                "encoded-password",
                FULL_NAME,
                UserStatus.ACTIVE,
                null,
                NOW,
                NOW
        );

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(users.findById(userId))
                .thenReturn(Optional.of(unverified));

        assertThrows(
                AccessDeniedException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(
                links,
                customers,
                audit
        );
    }

    @Test
    void shouldRejectRelationshipFromAnotherTenant() {

        prepareActiveAccount();

        CustomerAccountLink invalidLink =
                CustomerAccountLink.create(
                        userId,
                        UUID.randomUUID(),
                        customerId,
                        NOW
                );

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.of(invalidLink));

        assertThrows(
                AccessDeniedException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(
                customers,
                conflicts,
                audit
        );
    }

    @Test
    void shouldRejectIneligibleLinkedCustomer() {

        prepareActiveAccount();

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        NOW
                );

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.of(link));

        when(eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )).thenReturn(false);

        assertThrows(
                CustomerRelationshipRequiredException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(
                customers,
                conflicts,
                audit
        );
    }

    @Test
    void shouldNotAutomaticallyClaimHistoricalCustomer() {

        prepareActiveAccount();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(conflicts.existsByContact(
                eq(tenantId),
                anyString(),
                anyString()
        )).thenReturn(true);

        assertThrows(
                CustomerRelationshipRequiredException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(customers, audit);

        verify(links, never())
                .insertIfAbsent(any());
    }

    @Test
    void shouldCreateCustomerRelationshipAndAudit() {

        Customer customer = prepareNewCustomer();

        when(links.insertIfAbsent(any()))
                .thenReturn(true);

        UUID result = service.resolve(
                userId,
                tenantId,
                PHONE
        );

        assertEquals(
                customer.getId(),
                result
        );

        ArgumentCaptor<CustomerAccountLink> linkCaptor =
                ArgumentCaptor.forClass(
                        CustomerAccountLink.class
                );

        ArgumentCaptor<CustomerAccountLinkAudit> auditCaptor =
                ArgumentCaptor.forClass(
                        CustomerAccountLinkAudit.class
                );

        verify(links)
                .insertIfAbsent(linkCaptor.capture());

        verify(audit)
                .append(auditCaptor.capture());

        CustomerAccountLink link =
                linkCaptor.getValue();

        CustomerAccountLinkAudit event =
                auditCaptor.getValue();

        assertEquals(userId, link.userId());

        assertEquals(tenantId, link.tenantId());

        assertEquals(
                customer.getId(),
                link.customerId()
        );

        assertEquals(userId, event.userId());

        assertEquals(tenantId, event.tenantId());

        assertEquals(
                customer.getId(),
                event.customerId()
        );

        assertEquals(
                CustomerAccountLinkAudit.EventType.LINK_CREATED,
                event.eventType()
        );

        assertEquals(
                CustomerAccountLinkProof.AUTHENTICATED_BOOKING,
                event.proofType()
        );

        assertEquals(NOW, event.occurredAt());

        InOrder order = inOrder(
                eligibility,
                users,
                links,
                conflicts,
                customers,
                audit
        );

        order.verify(eligibility)
                .lockActiveAccount(userId);

        order.verify(users)
                .findById(userId);

        order.verify(links)
                .findByUserIdAndTenantId(
                        userId,
                        tenantId
                );

        order.verify(conflicts)
                .existsByContact(
                        eq(tenantId),
                        anyString(),
                        anyString()
                );

        order.verify(customers)
                .create(
                        eq(tenantId),
                        anyString(),
                        anyString(),
                        anyString(),
                        isNull()
                );

        order.verify(links)
                .insertIfAbsent(any());

        order.verify(audit)
                .append(any());
    }

    @Test
    void shouldRejectConcurrentRelationshipConflict() {

        prepareNewCustomer();

        when(links.insertIfAbsent(any()))
                .thenReturn(false);

        assertThrows(
                CustomerRelationshipRequiredException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldPropagateAuditFailure() {

        prepareNewCustomer();

        when(links.insertIfAbsent(any()))
                .thenReturn(true);

        IllegalStateException failure =
                new IllegalStateException(
                        "Audit unavailable"
                );

        doThrow(failure)
                .when(audit)
                .append(any());

        var thrown = assertThrows(
                IllegalStateException.class,
                () -> service.resolve(
                        userId,
                        tenantId,
                        PHONE
                )
        );

        assertSame(failure, thrown);
    }

    private void prepareActiveAccount() {

        when(eligibility.lockActiveAccount(userId))
                .thenReturn(true);

        when(users.findById(userId))
                .thenReturn(Optional.of(user));
    }

    private Customer prepareNewCustomer() {

        prepareActiveAccount();

        when(links.findByUserIdAndTenantId(
                userId,
                tenantId
        )).thenReturn(Optional.empty());

        when(conflicts.existsByContact(
                eq(tenantId),
                anyString(),
                anyString()
        )).thenReturn(false);

        Customer customer = Customer.create(
                tenantId,
                FULL_NAME,
                PHONE,
                EMAIL,
                null
        );

        when(customers.create(
                eq(tenantId),
                anyString(),
                anyString(),
                anyString(),
                isNull()
        )).thenReturn(customer);

        return customer;
    }
}
