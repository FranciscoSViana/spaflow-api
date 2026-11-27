package com.spaflow.shared.support;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

public final class TestJwtKeys {

    private static final KeyPair KEY_PAIR = generateKeyPair();

    private TestJwtKeys() {
    }

    private static KeyPair generateKeyPair() {

        try {

            KeyPairGenerator generator =
                    KeyPairGenerator.getInstance("RSA");

            generator.initialize(2048);

            return generator.generateKeyPair();

        } catch (GeneralSecurityException exception) {

            throw new IllegalStateException(
                    "Não foi possível gerar as chaves RSA de teste.",
                    exception
            );
        }
    }

    public static String privateKeyBase64() {

        return Base64.getEncoder()
                .encodeToString(
                        KEY_PAIR.getPrivate().getEncoded()
                );
    }

    public static String publicKeyBase64() {

        return Base64.getEncoder()
                .encodeToString(
                        KEY_PAIR.getPublic().getEncoded()
                );
    }

    public static void register(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spaflow.security.jwt.private-key-base64",
                TestJwtKeys::privateKeyBase64
        );

        registry.add(
                "spaflow.security.jwt.public-key-base64",
                TestJwtKeys::publicKeyBase64
        );
    }
}
