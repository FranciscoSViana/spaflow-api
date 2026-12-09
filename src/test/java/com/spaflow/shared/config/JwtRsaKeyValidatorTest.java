package com.spaflow.shared.config;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class JwtRsaKeyValidatorTest {

    private static KeyPair rsa1024;

    private static KeyPair rsa2048;

    private static KeyPair anotherRsa2048;

    private static KeyPair rsa3072;

    private static KeyPair ec256;

    @BeforeAll
    static void generateKeys()
            throws GeneralSecurityException {

        rsa1024 = generateRsa(1024);

        rsa2048 = generateRsa(2048);

        anotherRsa2048 = generateRsa(2048);

        rsa3072 = generateRsa(3072);

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("EC");

        generator.initialize(
                new ECGenParameterSpec("secp256r1")
        );

        ec256 = generator.generateKeyPair();
    }

    @Test
    void shouldAcceptRsa2048() {

        var keys = assertDoesNotThrow(
                () -> validate(rsa2048)
        );

        assertNotNull(keys.privateKey());

        assertNotNull(keys.publicKey());

        assertEquals(
                2048,
                keys.publicKey()
                        .getModulus()
                        .bitLength()
        );
    }

    @Test
    void shouldAcceptRsa3072() {

        var keys = assertDoesNotThrow(
                () -> validate(rsa3072)
        );

        assertEquals(
                3072,
                keys.publicKey()
                        .getModulus()
                        .bitLength()
        );
    }

    @Test
    void shouldRejectRsa1024() {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> validate(rsa1024)
                );

        assertTrue(
                exception.getMessage().contains("2048")
        );
    }

    @Test
    void shouldRejectDifferentRsaKeyPairs() {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                privateKey(rsa2048),
                                publicKey(anotherRsa2048)
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("mesmo par")
        );
    }

    @Test
    void shouldRejectDifferentRsaKeySizes() {

        assertThrows(
                IllegalStateException.class,
                () -> JwtRsaKeyValidator.validate(
                        privateKey(rsa2048),
                        publicKey(rsa3072)
                )
        );
    }

    @Test
    void shouldRejectEcPrivateKey() {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                privateKey(ec256),
                                publicKey(rsa2048)
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("privada")
        );
    }

    @Test
    void shouldRejectEcPublicKey() {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                privateKey(rsa2048),
                                publicKey(ec256)
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("pública")
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-base64!",
            "YWJj"
    })
    void shouldRejectInvalidPrivateKey(
            String invalid
    ) {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                invalid,
                                publicKey(rsa2048)
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("privada")
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "invalid-base64!",
            "YWJj"
    })
    void shouldRejectInvalidPublicKey(
            String invalid
    ) {

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                privateKey(rsa2048),
                                invalid
                        )
                );

        assertTrue(
                exception.getMessage()
                        .contains("pública")
        );
    }

    @Test
    void shouldRejectSwappedKeyFormats() {

        assertThrows(
                IllegalStateException.class,
                () -> JwtRsaKeyValidator.validate(
                        publicKey(rsa2048),
                        privateKey(rsa2048)
                )
        );
    }

    @Test
    void shouldNotExposeInvalidPrivateKey() {

        String sensitiveValue =
                "invalid-sensitive-private-key!";

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                sensitiveValue,
                                publicKey(rsa2048)
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains(sensitiveValue)
        );
    }

    @Test
    void shouldNotExposeInvalidPublicKey() {

        String sensitiveValue =
                "invalid-sensitive-public-key!";

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> JwtRsaKeyValidator.validate(
                                privateKey(rsa2048),
                                sensitiveValue
                        )
                );

        assertFalse(
                exception.getMessage()
                        .contains(sensitiveValue)
        );
    }

    @Test
    void shouldRedactKeysFromToString() {

        var keys = validate(rsa2048);

        assertEquals(
                "ValidatedKeys["
                        + "privateKey=REDACTED, "
                        + "publicKey=REDACTED]",
                keys.toString()
        );

        assertFalse(
                keys.toString()
                        .contains(privateKey(rsa2048))
        );

        assertFalse(
                keys.toString()
                        .contains(publicKey(rsa2048))
        );
    }

    @Test
    void shouldProduceUsableCryptographicKeyPair()
            throws GeneralSecurityException {

        var keys = validate(rsa2048);

        byte[] message = {
                1, 2, 3, 4, 5
        };

        Signature signer =
                Signature.getInstance("SHA256withRSA");

        signer.initSign(keys.privateKey());

        signer.update(message);

        byte[] signed = signer.sign();

        Signature verifier =
                Signature.getInstance("SHA256withRSA");

        verifier.initVerify(keys.publicKey());

        verifier.update(message);

        assertTrue(verifier.verify(signed));
    }

    @Test
    void shouldPreserveOriginalKeyMaterial() {

        var keys = validate(rsa2048);

        assertEquals(
                privateKey(rsa2048),
                Base64.getEncoder().encodeToString(
                        keys.privateKey().getEncoded()
                )
        );

        assertEquals(
                publicKey(rsa2048),
                Base64.getEncoder().encodeToString(
                        keys.publicKey().getEncoded()
                )
        );
    }

    private static KeyPair generateRsa(
            int bits
    ) throws GeneralSecurityException {

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(bits);

        return generator.generateKeyPair();
    }

    private static JwtRsaKeyValidator.ValidatedKeys
    validate(KeyPair pair) {

        return JwtRsaKeyValidator.validate(
                privateKey(pair),
                publicKey(pair)
        );
    }

    private static String privateKey(KeyPair pair) {

        return Base64.getEncoder().encodeToString(
                pair.getPrivate().getEncoded()
        );
    }

    private static String publicKey(KeyPair pair) {

        return Base64.getEncoder().encodeToString(
                pair.getPublic().getEncoded()
        );
    }
}
