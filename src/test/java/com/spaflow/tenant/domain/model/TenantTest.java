
package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TenantTest {

    @Test
    void shouldCreateValidTenant() {
        Tenant tenant = Tenant.create(
                "Spa da Lu",
                "spa-da-lu",
                "America/Sao_Paulo"
        );

        assertNotNull(tenant.getId());
        assertEquals("Spa da Lu", tenant.getName());
        assertEquals("spa-da-lu", tenant.getSlug());
        assertEquals(TenantStatus.ACTIVE, tenant.getStatus());
        assertTrue(tenant.canOperate());
        assertNotNull(tenant.getCreatedAt());
    }

    @Test
    void shouldNormalizeSlug() {
        Tenant tenant = Tenant.create(
                "Spa da Lu",
                " SPA-DA-LU ",
                "America/Sao_Paulo"
        );

        assertEquals("spa-da-lu", tenant.getSlug());
    }

    @Test
    void shouldRejectBlankName() {
        assertThrows(
                TenantDomainException.class,
                () -> Tenant.create(
                        " ",
                        "spa-da-lu",
                        "America/Sao_Paulo"
                )
        );
    }

    @Test
    void shouldRejectInvalidSlug() {
        assertThrows(
                TenantDomainException.class,
                () -> Tenant.create(
                        "Spa da Lu",
                        "spa_da_lu",
                        "America/Sao_Paulo"
                )
        );
    }

    @Test
    void shouldRejectInvalidTimezone() {
        assertThrows(
                TenantDomainException.class,
                () -> Tenant.create(
                        "Spa da Lu",
                        "spa-da-lu",
                        "Invalid/Timezone"
                )
        );
    }

    @Test
    void shouldNotAllowSuspendedTenantToOperate() {
        assertFalse(TenantStatus.SUSPENDED.canOperate());
        assertFalse(TenantStatus.CANCELLED.canOperate());
    }
}
