package com.spaflow.customer.domain.model;

import com.spaflow.customer.domain.exception.CustomerDomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerAccountLinkTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    private final Instant now =
            Instant.parse("2026-12-09T12:00:00Z");

    @Test
    void shouldCreateCustomerAccountLink() {

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        assertNotNull(link.id());
        assertEquals(userId, link.userId());
        assertEquals(tenantId, link.tenantId());
        assertEquals(customerId, link.customerId());
        assertEquals(now, link.linkedAt());
    }

    @Test
    void shouldRejectNullId() {

        assertThrows(
                CustomerDomainException.class,
                () -> new CustomerAccountLink(
                        null,
                        userId,
                        tenantId,
                        customerId,
                        now
                )
        );
    }

    @Test
    void shouldRejectNullUserId() {

        assertThrows(
                CustomerDomainException.class,
                () -> CustomerAccountLink.create(
                        null,
                        tenantId,
                        customerId,
                        now
                )
        );
    }

    @Test
    void shouldRejectNullTenantId() {

        assertThrows(
                CustomerDomainException.class,
                () -> CustomerAccountLink.create(
                        userId,
                        null,
                        customerId,
                        now
                )
        );
    }

    @Test
    void shouldRejectNullCustomerId() {

        assertThrows(
                CustomerDomainException.class,
                () -> CustomerAccountLink.create(
                        userId,
                        tenantId,
                        null,
                        now
                )
        );
    }

    @Test
    void shouldRejectNullLinkedAt() {

        assertThrows(
                CustomerDomainException.class,
                () -> CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        null
                )
        );
    }

    @Test
    void shouldRecognizeCorrectUserAndTenant() {

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        assertTrue(
                link.belongsTo(userId, tenantId)
        );
    }

    @Test
    void shouldRejectDifferentUser() {

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        assertFalse(
                link.belongsTo(
                        UUID.randomUUID(),
                        tenantId
                )
        );
    }

    @Test
    void shouldRejectDifferentTenant() {

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        assertFalse(
                link.belongsTo(
                        userId,
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldAllowSameUserInDifferentTenants() {

        UUID anotherTenantId = UUID.randomUUID();

        CustomerAccountLink first =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        CustomerAccountLink second =
                CustomerAccountLink.create(
                        userId,
                        anotherTenantId,
                        UUID.randomUUID(),
                        now
                );

        assertEquals(first.userId(), second.userId());
        assertNotEquals(first.id(), second.id());
        assertNotEquals(first.tenantId(), second.tenantId());
        assertNotEquals(first.customerId(), second.customerId());
    }
}
