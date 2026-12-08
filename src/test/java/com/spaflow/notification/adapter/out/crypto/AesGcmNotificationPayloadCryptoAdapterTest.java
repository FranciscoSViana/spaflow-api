package com.spaflow.notification.adapter.out.crypto;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AesGcmNotificationPayloadCryptoAdapterTest {

    private final UUID tenantId = UUID.randomUUID();

    private final UUID notificationId = UUID.randomUUID();

    private final NotificationMessage message =
            new NotificationMessage(
                    NotificationChannel.EMAIL,
                    "cliente@example.com",
                    "Agendamento confirmado",
                    "Seu atendimento foi confirmado."
            );

    private String keyV1;

    private String keyV2;

    private AesGcmNotificationPayloadCryptoAdapter adapter;

    @BeforeEach
    void setUp() {

        keyV1 = generateKey();
        keyV2 = generateKey();

        adapter = createAdapter(
                "v1",
                Map.of("v1", keyV1)
        );
    }

    @Test
    void shouldEncryptAndDecryptMessage() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        assertEquals("v1", encrypted.keyVersion());

        assertEquals(
                message,
                adapter.decrypt(
                        tenantId,
                        notificationId,
                        encrypted
                )
        );
    }

    @Test
    void shouldGenerateDifferentCiphertexts() {

        var first = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        var second = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        assertNotEquals(
                first.ciphertext(),
                second.ciphertext()
        );
    }

    @Test
    void shouldRejectDifferentTenant() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        assertThrows(
                NotificationDomainException.class,
                () -> adapter.decrypt(
                        UUID.randomUUID(),
                        notificationId,
                        encrypted
                )
        );
    }

    @Test
    void shouldRejectDifferentNotification() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        assertThrows(
                NotificationDomainException.class,
                () -> adapter.decrypt(
                        tenantId,
                        UUID.randomUUID(),
                        encrypted
                )
        );
    }

    @Test
    void shouldRejectTamperedCiphertext() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        byte[] bytes = Base64.getDecoder()
                .decode(encrypted.ciphertext());

        bytes[bytes.length - 1] ^= 1;

        var tampered = new EncryptedNotificationPayload(
                Base64.getEncoder().encodeToString(bytes),
                "v1"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> adapter.decrypt(
                        tenantId,
                        notificationId,
                        tampered
                )
        );
    }

    @Test
    void shouldDecryptOldPayloadAfterKeyRotation() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        var rotated = createAdapter(
                "v2",
                Map.of(
                        "v1", keyV1,
                        "v2", keyV2
                )
        );

        assertEquals(
                message,
                rotated.decrypt(
                        tenantId,
                        notificationId,
                        encrypted
                )
        );

        assertEquals(
                "v2",
                rotated.encrypt(
                        tenantId,
                        notificationId,
                        message
                ).keyVersion()
        );
    }

    @Test
    void shouldRejectUnknownKeyVersion() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        var unknown = new EncryptedNotificationPayload(
                encrypted.ciphertext(),
                "unknown"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> adapter.decrypt(
                        tenantId,
                        notificationId,
                        unknown
                )
        );
    }

    @Test
    void shouldRejectChangedKeyVersionEvenWithSameKey() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        var rotated = createAdapter(
                "v2",
                Map.of(
                        "v1", keyV1,
                        "v2", keyV1
                )
        );

        var tampered = new EncryptedNotificationPayload(
                encrypted.ciphertext(),
                "v2"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> rotated.decrypt(
                        tenantId,
                        notificationId,
                        tampered
                )
        );
    }

    @Test
    void shouldRejectInvalidKeyLength() {

        String invalid = Base64.getEncoder()
                .encodeToString(new byte[16]);

        assertThrows(
                IllegalStateException.class,
                () -> createAdapter(
                        "v1",
                        Map.of("v1", invalid)
                )
        );
    }

    @Test
    void shouldRejectMissingActiveKey() {

        assertThrows(
                IllegalStateException.class,
                () -> createAdapter(
                        "v2",
                        Map.of("v1", keyV1)
                )
        );
    }

    @Test
    void shouldFailClosedWithoutConfiguredKeys() {

        var unconfigured = createAdapter(
                null,
                Map.of()
        );

        assertThrows(
                NotificationDomainException.class,
                () -> unconfigured.encrypt(
                        tenantId,
                        notificationId,
                        message
                )
        );
    }

    @Test
    void shouldNotExposeSensitiveDataInToString() {

        var encrypted = adapter.encrypt(
                tenantId,
                notificationId,
                message
        );

        assertFalse(
                message.toString()
                        .contains(message.destination())
        );

        assertFalse(
                encrypted.toString()
                        .contains(encrypted.ciphertext())
        );

        var properties = new NotificationCryptoProperties(
                "v1",
                Map.of("v1", keyV1)
        );

        assertFalse(
                properties.toString().contains(keyV1)
        );
    }

    private AesGcmNotificationPayloadCryptoAdapter createAdapter(
            String activeVersion,
            Map<String, String> keys
    ) {

        return new AesGcmNotificationPayloadCryptoAdapter(
                new ObjectMapper(),
                new NotificationCryptoProperties(
                        activeVersion,
                        keys
                )
        );
    }

    private String generateKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }
}
