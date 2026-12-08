package com.spaflow.financial.application.usecase;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class FinancialRequestFingerprint {

    private FinancialRequestFingerprint() {
    }

    public static String calculate(String... fields) {

        if (fields == null) {

            throw new IllegalArgumentException(
                    "Campos do fingerprint obrigatórios."
            );
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            append(digest, "spaflow-financial-v1");

            for (String field : fields) {

                append(digest, field);
            }

            return HexFormat.of()
                    .formatHex(digest.digest());

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "SHA-256 indisponível.",
                    exception
            );
        }
    }

    private static void append(
            MessageDigest digest,
            String value
    ) {

        if (value == null) {

            digest.update(
                    ByteBuffer.allocate(Integer.BYTES)
                            .putInt(-1)
                            .array()
            );

            return;
        }

        byte[] bytes =
                value.getBytes(StandardCharsets.UTF_8);

        digest.update(
                ByteBuffer.allocate(Integer.BYTES)
                        .putInt(bytes.length)
                        .array()
        );

        digest.update(bytes);
    }
}
