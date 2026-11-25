package com.spaflow.customer.application.usecase;

import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OtpPayloadCryptoServiceTest {

    private OtpPayloadCryptoService newService() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);

        return new OtpPayloadCryptoService(
                Base64.getEncoder().encodeToString(key),
                "v1"
        );
    }

    @Test
    void shouldEncryptAndDecryptPayload() {
        var crypto = newService();
        UUID tenantId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();

        String plaintext = "123456\nmaria@example.com";

        String encrypted = crypto.encrypt(
                tenantId,
                notificationId,
                plaintext
        );

        assertNotEquals(plaintext, encrypted);

        assertEquals(
                plaintext,
                crypto.decrypt(
                        tenantId,
                        notificationId,
                        encrypted
                )
        );
    }

    @Test
    void shouldRejectDifferentTenant() {
        var crypto = newService();

        UUID tenantId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();

        String encrypted = crypto.encrypt(
                tenantId,
                notificationId,
                "123456\n+5511999999999"
        );

        assertThrows(
                IllegalStateException.class,
                () -> crypto.decrypt(
                        UUID.randomUUID(),
                        notificationId,
                        encrypted
                )
        );
    }

    @Test
    void shouldProduceDifferentCiphertexts() {
        var crypto = newService();

        UUID tenantId = UUID.randomUUID();
        UUID notificationId = UUID.randomUUID();

        String first = crypto.encrypt(
                tenantId, notificationId, "123456"
        );

        String second = crypto.encrypt(
                tenantId, notificationId, "123456"
        );

        assertNotEquals(first, second);
    }
}
