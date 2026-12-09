package com.spaflow.shared.config;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

public final class JwtRsaKeyValidator {

    private static final int MINIMUM_RSA_BITS = 2048;

    private static final String KEY_ALGORITHM = "RSA";

    private static final String SIGNATURE_ALGORITHM =
            "SHA256withRSA";

    private static final byte[] VALIDATION_MESSAGE =
            "SpaFlow JWT RSA key pair validation"
                    .getBytes(StandardCharsets.UTF_8);

    private JwtRsaKeyValidator() {
    }

    public static ValidatedKeys validate(
            String privateKeyBase64,
            String publicKeyBase64
    ) {

        RSAPrivateKey privateKey =
                parsePrivateKey(privateKeyBase64);

        RSAPublicKey publicKey =
                parsePublicKey(publicKeyBase64);

        validateKeySize(privateKey, publicKey);

        validateModulus(privateKey, publicKey);

        validateSignature(privateKey, publicKey);

        return new ValidatedKeys(
                privateKey,
                publicKey
        );
    }

    private static RSAPrivateKey parsePrivateKey(
            String encoded
    ) {

        byte[] decoded = null;

        try {

            decoded = decode(encoded);

            return (RSAPrivateKey)
                    KeyFactory.getInstance(KEY_ALGORITHM)
                            .generatePrivate(
                                    new PKCS8EncodedKeySpec(
                                            decoded
                                    )
                            );

        } catch (
                GeneralSecurityException
                | IllegalArgumentException
                | ClassCastException exception
        ) {

            throw new IllegalStateException(
                    "Chave privada JWT RSA inválida."
            );

        } finally {

            clear(decoded);
        }
    }

    private static RSAPublicKey parsePublicKey(
            String encoded
    ) {

        byte[] decoded = null;

        try {

            decoded = decode(encoded);

            return (RSAPublicKey)
                    KeyFactory.getInstance(KEY_ALGORITHM)
                            .generatePublic(
                                    new X509EncodedKeySpec(
                                            decoded
                                    )
                            );

        } catch (
                GeneralSecurityException
                | IllegalArgumentException
                | ClassCastException exception
        ) {

            throw new IllegalStateException(
                    "Chave pública JWT RSA inválida."
            );

        } finally {

            clear(decoded);
        }
    }

    private static byte[] decode(String encoded) {

        if (encoded == null || encoded.isBlank()) {

            throw new IllegalArgumentException(
                    "Material criptográfico obrigatório."
            );
        }

        return Base64.getDecoder().decode(encoded);
    }

    private static void validateKeySize(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey
    ) {

        int privateBits =
                privateKey.getModulus().bitLength();

        int publicBits =
                publicKey.getModulus().bitLength();

        if (privateBits < MINIMUM_RSA_BITS
                || publicBits < MINIMUM_RSA_BITS) {

            throw new IllegalStateException(
                    "Chaves JWT RSA devem possuir "
                            + "no mínimo "
                            + MINIMUM_RSA_BITS
                            + " bits."
            );
        }
    }

    private static void validateModulus(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey
    ) {

        if (!privateKey.getModulus()
                .equals(publicKey.getModulus())) {

            throw new IllegalStateException(
                    "As chaves JWT RSA não pertencem "
                            + "ao mesmo par criptográfico."
            );
        }
    }

    private static void validateSignature(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey
    ) {

        byte[] signed = null;

        try {

            Signature signer =
                    Signature.getInstance(
                            SIGNATURE_ALGORITHM
                    );

            signer.initSign(privateKey);

            signer.update(VALIDATION_MESSAGE);

            signed = signer.sign();

            Signature verifier =
                    Signature.getInstance(
                            SIGNATURE_ALGORITHM
                    );

            verifier.initVerify(publicKey);

            verifier.update(VALIDATION_MESSAGE);

            if (!verifier.verify(signed)) {

                throw new IllegalStateException(
                        "Falha na validação criptográfica "
                                + "do par de chaves JWT RSA."
                );
            }

        } catch (GeneralSecurityException exception) {

            throw new IllegalStateException(
                    "Não foi possível validar "
                            + "o par de chaves JWT RSA."
            );

        } finally {

            clear(signed);
        }
    }

    private static void clear(byte[] value) {

        if (value != null) {

            Arrays.fill(value, (byte) 0);
        }
    }

    public record ValidatedKeys(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey
    ) {

        @Override
        public String toString() {

            return "ValidatedKeys["
                    + "privateKey=REDACTED, "
                    + "publicKey=REDACTED]";
        }
    }
}
