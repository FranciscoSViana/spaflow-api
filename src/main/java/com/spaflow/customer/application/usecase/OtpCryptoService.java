package com.spaflow.customer.application.usecase;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class OtpCryptoService {

    private static final SecureRandom RANDOM =
            new SecureRandom();

    private final byte[] secret;

    public OtpCryptoService(
            @Value("${spaflow.public-booking.verification.hmac-secret-base64}")
            String secretBase64
    ) {
        this.secret = Base64.getDecoder()
                .decode(secretBase64);

        if (secret.length < 32) {
            throw new IllegalArgumentException(
                    "A chave HMAC deve ter pelo menos 256 bits."
            );
        }
    }

    public String generateCode() {
        return "%06d".formatted(
                RANDOM.nextInt(1_000_000)
        );
    }

    public String generateToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    public String hashCode(
            UUID tenantId,
            UUID verificationId,
            String channel,
            String code
    ) {
        String payload = String.join(
                ":",
                "SPAFLOW_OTP_V1",
                tenantId.toString(),
                verificationId.toString(),
                channel,
                code
        );

        try {
            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(
                    new SecretKeySpec(secret, "HmacSHA256")
            );

            return HexFormat.of().formatHex(
                    mac.doFinal(
                            payload.getBytes(StandardCharsets.UTF_8)
                    )
            );

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Falha ao calcular HMAC do OTP.",
                    exception
            );
        }
    }

    public boolean matchesCode(
            UUID tenantId,
            UUID verificationId,
            String channel,
            String submittedCode,
            String storedHash
    ) {
        if (submittedCode == null
                || !submittedCode.matches("\\d{6}")
                || storedHash == null) {
            return false;
        }

        byte[] expected;
        byte[] actual;

        try {
            expected = HexFormat.of()
                    .parseHex(storedHash);

            actual = HexFormat.of()
                    .parseHex(
                            hashCode(
                                    tenantId,
                                    verificationId,
                                    channel,
                                    submittedCode
                            )
                    );

        } catch (IllegalArgumentException exception) {
            return false;
        }

        return MessageDigest.isEqual(expected, actual);
    }

    public String hashToken(String token) {
        try {
            byte[] digest = MessageDigest
                    .getInstance("SHA-256")
                    .digest(
                            token.getBytes(StandardCharsets.UTF_8)
                    );

            return HexFormat.of().formatHex(digest);

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Falha ao calcular hash do token.",
                    exception
            );
        }
    }
}
