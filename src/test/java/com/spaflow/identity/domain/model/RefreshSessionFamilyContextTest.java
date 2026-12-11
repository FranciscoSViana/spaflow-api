package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RefreshSessionFamilyContextTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @Test
    void shouldCreateTenantFamily() {

        var family = RefreshSessionFamily.create(
                userId,
                tenantId,
                AuthenticationContext.TENANT,
                NOW
        );

        assertEquals(tenantId, family.tenantId());

        assertEquals(
                AuthenticationContext.TENANT,
                family.authenticationContext()
        );

        assertTrue(family.isActive());
    }

    @Test
    void shouldCreatePlatformFamilyWithoutTenant() {

        var family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.PLATFORM,
                NOW
        );

        assertNull(family.tenantId());

        assertEquals(
                AuthenticationContext.PLATFORM,
                family.authenticationContext()
        );
    }

    @Test
    void shouldCreateCustomerFamilyWithoutTenant() {

        var family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW
        );

        assertNull(family.tenantId());

        assertEquals(
                AuthenticationContext.CUSTOMER,
                family.authenticationContext()
        );
    }

    @Test
    void shouldRejectTenantFamilyWithoutTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> RefreshSessionFamily.create(
                        userId,
                        null,
                        AuthenticationContext.TENANT,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectPlatformFamilyWithTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> RefreshSessionFamily.create(
                        userId,
                        tenantId,
                        AuthenticationContext.PLATFORM,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectCustomerFamilyWithTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> RefreshSessionFamily.create(
                        userId,
                        tenantId,
                        AuthenticationContext.CUSTOMER,
                        NOW
                )
        );
    }

    @Test
    void shouldRejectNullAuthenticationContext() {

        assertThrows(
                NullPointerException.class,
                () -> RefreshSessionFamily.create(
                        userId,
                        null,
                        null,
                        NOW
                )
        );
    }

    @Test
    void shouldPreserveContextDuringRevocation() {

        var family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW
        );

        var revoked = family.revoke(
                NOW.plusSeconds(60),
                "LOGOUT"
        );

        assertFalse(revoked.isActive());

        assertEquals(
                AuthenticationContext.CUSTOMER,
                revoked.authenticationContext()
        );

        assertEquals(family.id(), revoked.id());
        assertEquals(family.userId(), revoked.userId());
    }

    @Test
    void shouldRejectDifferentRequestedContext() {

        var family = RefreshSessionFamily.create(
                userId,
                null,
                AuthenticationContext.CUSTOMER,
                NOW
        );

        assertTrue(
                family.belongsToContext(
                        AuthenticationContext.CUSTOMER
                )
        );

        assertFalse(
                family.belongsToContext(
                        AuthenticationContext.PLATFORM
                )
        );

        assertFalse(
                family.belongsToContext(
                        AuthenticationContext.TENANT
                )
        );
    }

    @Test
    void shouldPreserveLegacyTenantFactory() {

        var family = RefreshSessionFamily.create(
                userId,
                tenantId,
                NOW
        );

        assertEquals(
                AuthenticationContext.TENANT,
                family.authenticationContext()
        );
    }

    @Test
    void shouldPreserveLegacyGlobalConstructor() {

        var family = new RefreshSessionFamily(
                UUID.randomUUID(),
                userId,
                null,
                NOW,
                null,
                null
        );

        assertEquals(
                AuthenticationContext.PLATFORM,
                family.authenticationContext()
        );
    }
}
