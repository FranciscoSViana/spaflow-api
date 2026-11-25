package com.spaflow.booking.application.usecase;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class PublicBookingAccessTokenCryptoService {

    private static final int TOKEN_BYTES = 32;

    private static final String HASH_CONTEXT =
            "SPAFLOW_BOOKING_ACCESS_V1:";

    private final SecureRandom secureRandom =
            new SecureRandom();

    public String generateToken() {

        byte[] bytes = new byte[TOKEN_BYTES];

        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    public boolean isValidFormat(String token) {

        return token != null
                && token.length() == 43
                && token.matches("^[A-Za-z0-9_-]{43}$");
    }

    public String hashToken(String token) {

        if (!isValidFormat(token)) {

            throw new IllegalArgumentException(
                    "Formato da credencial inválido."
            );
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    (HASH_CONTEXT + token)
                            .getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo criptográfico indisponível.",
                    exception
            );
        }
    }
}
