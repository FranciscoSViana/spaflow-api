package com.spaflow.customer.application.usecase;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;

@Service
public class OtpPayloadCryptoService {

    private static final int IV_SIZE = 12;
    private static final int TAG_BITS = 128;

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;
    private final String keyVersion;

    public OtpPayloadCryptoService(
            @Value("${spaflow.public-booking.verification.outbox-key-base64}")
            String base64Key,
            @Value("${spaflow.public-booking.verification.outbox-key-version:v1}")
            String keyVersion
    ) {
        byte[] decoded = Base64.getDecoder().decode(base64Key);

        if (decoded.length != 32) {
            throw new IllegalArgumentException(
                    "A chave AES-GCM deve possuir 32 bytes"
            );
        }

        this.key = new SecretKeySpec(decoded, "AES");
        this.keyVersion = keyVersion;
    }

    public String keyVersion() {
        return keyVersion;
    }

    public String encrypt(
            UUID tenantId,
            UUID notificationId,
            String plaintext
    ) {
        try {
            byte[] iv = new byte[IV_SIZE];
            random.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.ENCRYPT_MODE,
                    key,
                    new GCMParameterSpec(TAG_BITS, iv)
            );

            cipher.updateAAD(
                    aad(tenantId, notificationId)
            );

            byte[] ciphertext = cipher.doFinal(
                    plaintext.getBytes(StandardCharsets.UTF_8)
            );

            ByteBuffer buffer = ByteBuffer.allocate(
                    iv.length + ciphertext.length
            );

            buffer.put(iv);
            buffer.put(ciphertext);

            return Base64.getEncoder().encodeToString(
                    buffer.array()
            );

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Falha ao criptografar notificação OTP",
                    exception
            );
        }
    }

    public String decrypt(
            UUID tenantId,
            UUID notificationId,
            String encryptedPayload
    ) {
        try {
            byte[] payload = Base64.getDecoder()
                    .decode(encryptedPayload);

            if (payload.length <= IV_SIZE + 16) {
                throw new IllegalArgumentException(
                        "Payload criptografado inválido"
                );
            }

            byte[] iv = new byte[IV_SIZE];
            byte[] ciphertext =
                    new byte[payload.length - IV_SIZE];

            System.arraycopy(
                    payload, 0, iv, 0, IV_SIZE
            );

            System.arraycopy(
                    payload, IV_SIZE,
                    ciphertext, 0,
                    ciphertext.length
            );

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(
                    Cipher.DECRYPT_MODE,
                    key,
                    new GCMParameterSpec(TAG_BITS, iv)
            );

            cipher.updateAAD(
                    aad(tenantId, notificationId)
            );

            return new String(
                    cipher.doFinal(ciphertext),
                    StandardCharsets.UTF_8
            );

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Falha ao descriptografar notificação OTP",
                    exception
            );
        }
    }

    private byte[] aad(
            UUID tenantId,
            UUID notificationId
    ) {
        return (
                "SPAFLOW_OUTBOX_V1:"
                        + tenantId
                        + ":"
                        + notificationId
        ).getBytes(StandardCharsets.UTF_8);
    }
}
