package com.spaflow.tenant.application.usecase;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

@Component
public final class TenantRegistrationTokenService {

    private static final int TOKEN_BYTES = 32;

    private static final Duration TOKEN_VALIDITY =
            Duration.ofHours(1);

    private static final String HASH_DOMAIN =
            "SPAFLOW_TENANT_REGISTRATION_V1:";

    private static final Pattern TOKEN_PATTERN =
            Pattern.compile(
                    "^[A-Za-z0-9_-]{43}$"
            );

    private final SecureRandom secureRandom =
            new SecureRandom();

    public IssuedToken issue(Instant now) {

        Objects.requireNonNull(
                now,
                "Data de emissao obrigatoria."
        );

        byte[] bytes = new byte[TOKEN_BYTES];

        try {

            secureRandom.nextBytes(bytes);

            String rawToken =
                    Base64.getUrlEncoder()
                            .withoutPadding()
                            .encodeToString(bytes);

            String tokenHash = hash(rawToken);

            return new IssuedToken(
                    rawToken,
                    tokenHash,
                    now,
                    now.plus(TOKEN_VALIDITY)
            );

        } finally {

            Arrays.fill(bytes, (byte) 0);
        }
    }

    public String hash(String rawToken) {

        if (rawToken == null
                || !TOKEN_PATTERN
                .matcher(rawToken)
                .matches()) {

            throw new IllegalArgumentException(
                    "Token de verificacao invalido."
            );
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance(
                            "SHA-256"
                    );

            byte[] result = digest.digest(
                    (HASH_DOMAIN + rawToken)
                            .getBytes(
                                    StandardCharsets.UTF_8
                            )
            );

            return HexFormat.of()
                    .formatHex(result);

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo de hash indisponivel.",
                    exception
            );
        }
    }

    public record IssuedToken(

            String rawToken,

            String tokenHash,

            Instant createdAt,

            Instant expiresAt

    ) {

        public IssuedToken {

            Objects.requireNonNull(rawToken);

            Objects.requireNonNull(tokenHash);

            Objects.requireNonNull(createdAt);

            Objects.requireNonNull(expiresAt);

            if (!expiresAt.isAfter(createdAt)) {

                throw new IllegalArgumentException(
                        "Validade do token invalida."
                );
            }
        }

        @Override
        public String toString() {

            return "IssuedToken["
                    + "rawToken=REDACTED"
                    + ", tokenHash=REDACTED"
                    + ", createdAt=" + createdAt
                    + ", expiresAt=" + expiresAt
                    + "]";
        }
    }
}
