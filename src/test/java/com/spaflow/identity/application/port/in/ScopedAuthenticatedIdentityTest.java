package com.spaflow.identity.application.port.in;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.AuthenticationRole;
import com.spaflow.identity.domain.model.TenantRole;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ScopedAuthenticatedIdentityTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private final String email = "usuario@example.test";
    private final String fullName = "Usuário Teste";

    @Test
    void shouldCreatePlatformIdentityWithoutTenant() {

        var identity =
                ScopedAuthenticatedIdentity.platform(
                        userId,
                        email,
                        fullName,
                        AuthenticationRole.PLATFORM_OWNER
                );

        assertEquals(userId, identity.userId());
        assertNull(identity.tenantId());

        assertEquals(
                AuthenticationContext.PLATFORM,
                identity.context()
        );

        assertEquals(
                AuthenticationRole.PLATFORM_OWNER,
                identity.role()
        );
    }

    @Test
    void shouldCreateTenantIdentity() {

        var existing = new AuthenticatedIdentity(
                userId,
                tenantId,
                email,
                fullName,
                TenantRole.TENANT_OWNER
        );

        var identity =
                ScopedAuthenticatedIdentity.tenant(existing);

        assertEquals(userId, identity.userId());
        assertEquals(tenantId, identity.tenantId());

        assertEquals(
                AuthenticationContext.TENANT,
                identity.context()
        );

        assertEquals(
                AuthenticationRole.TENANT_OWNER,
                identity.role()
        );
    }

    @Test
    void shouldCreateCustomerIdentityWithoutTenant() {

        var identity =
                ScopedAuthenticatedIdentity.customer(
                        userId,
                        email,
                        fullName
                );

        assertNull(identity.tenantId());

        assertEquals(
                AuthenticationContext.CUSTOMER,
                identity.context()
        );

        assertEquals(
                AuthenticationRole.CUSTOMER,
                identity.role()
        );
    }

    @Test
    void shouldRejectPlatformIdentityWithTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ScopedAuthenticatedIdentity(
                        userId,
                        tenantId,
                        email,
                        fullName,
                        AuthenticationContext.PLATFORM,
                        AuthenticationRole.PLATFORM_OWNER
                )
        );
    }

    @Test
    void shouldRejectCustomerIdentityWithTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ScopedAuthenticatedIdentity(
                        userId,
                        tenantId,
                        email,
                        fullName,
                        AuthenticationContext.CUSTOMER,
                        AuthenticationRole.CUSTOMER
                )
        );
    }

    @Test
    void shouldRejectTenantIdentityWithoutTenant() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ScopedAuthenticatedIdentity(
                        userId,
                        null,
                        email,
                        fullName,
                        AuthenticationContext.TENANT,
                        AuthenticationRole.TENANT_OWNER
                )
        );
    }

    @Test
    void shouldRejectPlatformRoleInCustomerContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ScopedAuthenticatedIdentity(
                        userId,
                        null,
                        email,
                        fullName,
                        AuthenticationContext.CUSTOMER,
                        AuthenticationRole.PLATFORM_OWNER
                )
        );
    }

    @Test
    void shouldRejectCustomerRoleInPlatformContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScopedAuthenticatedIdentity.platform(
                        userId,
                        email,
                        fullName,
                        AuthenticationRole.CUSTOMER
                )
        );
    }

    @Test
    void shouldRejectTenantRoleInPlatformContext() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScopedAuthenticatedIdentity.platform(
                        userId,
                        email,
                        fullName,
                        AuthenticationRole.TENANT_OWNER
                )
        );
    }

    @Test
    void shouldRejectNullUserId() {

        assertThrows(
                NullPointerException.class,
                () -> ScopedAuthenticatedIdentity.customer(
                        null,
                        email,
                        fullName
                )
        );
    }

    @Test
    void shouldRejectBlankEmail() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScopedAuthenticatedIdentity.customer(
                        userId,
                        " ",
                        fullName
                )
        );
    }

    @Test
    void shouldRejectBlankFullName() {

        assertThrows(
                IllegalArgumentException.class,
                () -> ScopedAuthenticatedIdentity.customer(
                        userId,
                        email,
                        " "
                )
        );
    }

    @Test
    void shouldKeepContextsIndependentForSameUser() {

        var platform =
                ScopedAuthenticatedIdentity.platform(
                        userId,
                        email,
                        fullName,
                        AuthenticationRole.PLATFORM_OWNER
                );

        var customer =
                ScopedAuthenticatedIdentity.customer(
                        userId,
                        email,
                        fullName
                );

        assertEquals(
                platform.userId(),
                customer.userId()
        );

        assertNotEquals(
                platform.context(),
                customer.context()
        );

        assertNotEquals(
                platform.role(),
                customer.role()
        );
    }

    @Test
    void shouldNotExposePersonalDataInToString() {

        var identity =
                ScopedAuthenticatedIdentity.customer(
                        userId,
                        email,
                        fullName
                );

        assertFalse(
                identity.toString().contains(email)
        );

        assertFalse(
                identity.toString().contains(fullName)
        );
    }
}
