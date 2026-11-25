package com.spaflow.tenant.domain.model;

import com.spaflow.tenant.domain.exception.TenantDomainException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TenantSettingsTest {

    @Test
    void shouldCreateValidSettings() {
        TenantSettings settings = new TenantSettings(
                UUID.randomUUID(),
                "Spa da Lu",
                null,
                "#556B2F",
                "#F5EBDD",
                "5511999999999",
                "contato@example.com",
                PaymentPolicy.NONE,
                30
        );

        assertEquals("Spa da Lu", settings.publicName());
        assertEquals(PaymentPolicy.NONE, settings.paymentPolicy());
    }

    @Test
    void shouldRejectInvalidColor() {
        assertThrows(
                TenantDomainException.class,
                () -> new TenantSettings(
                        UUID.randomUUID(),
                        "Spa da Lu",
                        null,
                        "verde",
                        null,
                        null,
                        null,
                        PaymentPolicy.NONE,
                        30
                )
        );
    }

    @Test
    void shouldRejectInvalidTtl() {
        assertThrows(
                TenantDomainException.class,
                () -> new TenantSettings(
                        UUID.randomUUID(),
                        "Spa da Lu",
                        null,
                        null,
                        null,
                        null,
                        null,
                        PaymentPolicy.NONE,
                        2
                )
        );
    }
}
