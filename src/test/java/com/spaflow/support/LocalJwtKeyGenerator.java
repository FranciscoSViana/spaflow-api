package com.spaflow.support;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

public class LocalJwtKeyGenerator {

    public static void main(String[] args) throws Exception {
        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(3072);

        KeyPair keyPair = generator.generateKeyPair();

        String privateKey = Base64.getEncoder()
                .encodeToString(
                        keyPair.getPrivate().getEncoded()
                );

        String publicKey = Base64.getEncoder()
                .encodeToString(
                        keyPair.getPublic().getEncoded()
                );

        System.out.println("JWT_PRIVATE_KEY_BASE64=" + privateKey);
        System.out.println("JWT_PUBLIC_KEY_BASE64=" + publicKey);
    }
}
