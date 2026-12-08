package com.spaflow.notification.adapter.out.crypto;

import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

@Component
@EnableConfigurationProperties(
        NotificationCryptoProperties.class
)
public class AesGcmNotificationPayloadCryptoAdapter implements NotificationPayloadCryptoPort {

    private static final String ALGORITHM =
            "AES/GCM/NoPadding";

    private static final int KEY_BYTES = 32;

    private static final int NONCE_BYTES = 12;

    private static final int TAG_BITS = 128;

    private static final int TAG_BYTES = 16;

    private static final String AAD_PREFIX =
            "SPAFLOW_NOTIFICATION_V1";

    private final ObjectMapper mapper;

    private final SecureRandom random =
            new SecureRandom();

    private final String activeKeyVersion;

    private final Map<String, SecretKey> keys;

    public AesGcmNotificationPayloadCryptoAdapter(
            ObjectMapper mapper,
            NotificationCryptoProperties properties
    ) {

        this.mapper = Objects.requireNonNull(mapper);

        this.activeKeyVersion =
                properties.activeKeyVersion();

        Map<String, SecretKey> configured =
                new HashMap<>();

        properties.keys().forEach((version, value) -> {

            validateVersion(version);

            byte[] decoded;

            try {

                decoded = Base64.getDecoder()
                        .decode(value);

            } catch (IllegalArgumentException exception) {

                throw new IllegalStateException(
                        "Invalid notification encryption key"
                );
            }

            try {

                if (decoded.length != KEY_BYTES) {

                    throw new IllegalStateException(
                            "Notification encryption requires AES-256"
                    );
                }

                configured.put(
                        version,
                        new SecretKeySpec(decoded, "AES")
                );

            } finally {

                Arrays.fill(decoded, (byte) 0);
            }
        });

        if (!configured.isEmpty()
                && !configured.containsKey(activeKeyVersion)) {

            throw new IllegalStateException(
                    "Active notification encryption key is missing"
            );
        }

        if (configured.isEmpty()
                && activeKeyVersion != null
                && !activeKeyVersion.isBlank()) {

            throw new IllegalStateException(
                    "Notification encryption keys are missing"
            );
        }

        this.keys = Map.copyOf(configured);
    }

    @Override
    public EncryptedNotificationPayload encrypt(
            UUID tenantId,
            UUID notificationId,
            NotificationMessage message
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(message);

        SecretKey key = requireKey(activeKeyVersion);

        byte[] plaintext = null;

        try {

            byte[] nonce = new byte[NONCE_BYTES];

            random.nextBytes(nonce);

            Cipher cipher = Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    key,
                    new GCMParameterSpec(TAG_BITS, nonce)
            );

            cipher.updateAAD(
                    aad(
                            tenantId,
                            notificationId,
                            activeKeyVersion
                    )
            );

            plaintext = mapper.writeValueAsBytes(message);

            byte[] encrypted =
                    cipher.doFinal(plaintext);

            byte[] combined = ByteBuffer
                    .allocate(nonce.length + encrypted.length)
                    .put(nonce)
                    .put(encrypted)
                    .array();

            return new EncryptedNotificationPayload(
                    Base64.getEncoder()
                            .encodeToString(combined),
                    activeKeyVersion
            );

        } catch (Exception exception) {

            throw new NotificationDomainException(
                    "Notification encryption failed"
            );

        } finally {

            if (plaintext != null) {

                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    @Override
    public NotificationMessage decrypt(
            UUID tenantId,
            UUID notificationId,
            EncryptedNotificationPayload payload
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(notificationId);
        Objects.requireNonNull(payload);

        SecretKey key = requireKey(payload.keyVersion());

        byte[] plaintext = null;

        try {

            byte[] combined = Base64.getDecoder()
                    .decode(payload.ciphertext());

            if (combined.length <= NONCE_BYTES + TAG_BYTES) {

                throw new NotificationDomainException(
                        "Invalid encrypted notification payload"
                );
            }

            byte[] nonce = Arrays.copyOfRange(
                    combined,
                    0,
                    NONCE_BYTES
            );

            byte[] ciphertext = Arrays.copyOfRange(
                    combined,
                    NONCE_BYTES,
                    combined.length
            );

            Cipher cipher = Cipher.getInstance(ALGORITHM);

            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    new GCMParameterSpec(TAG_BITS, nonce)
            );

            cipher.updateAAD(
                    aad(
                            tenantId,
                            notificationId,
                            payload.keyVersion()
                    )
            );

            plaintext = cipher.doFinal(ciphertext);

            return mapper.readValue(
                    plaintext,
                    NotificationMessage.class
            );

        } catch (Exception exception) {

            throw new NotificationDomainException(
                    "Notification decryption failed"
            );

        } finally {

            if (plaintext != null) {

                Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private SecretKey requireKey(String version) {

        if (version == null
                || !keys.containsKey(version)) {

            throw new NotificationDomainException(
                    "Notification encryption key unavailable"
            );
        }

        return keys.get(version);
    }

    private static void validateVersion(String version) {

        if (version == null
                || !version.matches("[a-zA-Z0-9_-]{1,32}")) {

            throw new IllegalStateException(
                    "Invalid notification encryption key version"
            );
        }
    }

    private static byte[] aad(
            UUID tenantId,
            UUID notificationId,
            String version
    ) {

        return (
                AAD_PREFIX
                        + "|" + tenantId
                        + "|" + notificationId
                        + "|" + version
        ).getBytes(StandardCharsets.UTF_8);
    }
}
