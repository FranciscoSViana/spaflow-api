package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TenantDomainTest {

    @Test
    void shouldNormalizeHostname() {
        TenantDomain domain = TenantDomain.create(
                UUID.randomUUID(),
                " AGENDA.SPADALU.COM.BR "
        );

        assertEquals(
                "agenda.spadalu.com.br",
                domain.hostname()
        );

        assertNull(domain.verifiedAt());
        assertFalse(domain.primary());
    }

    @Test
    void shouldRejectUrlInsteadOfHostname() {
        assertThrows(
                TenantDomainException.class,
                () -> TenantDomain.create(
                        UUID.randomUUID(),
                        "https://agenda.spadalu.com.br"
                )
        );
    }

    @Test
    void shouldRejectInvalidHostname() {
        assertThrows(
                TenantDomainException.class,
                () -> TenantDomain.create(
                        UUID.randomUUID(),
                        "invalid_hostname"
                )
        );
    }
}
