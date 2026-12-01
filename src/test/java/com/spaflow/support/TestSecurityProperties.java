package com.spaflow.support;

import com.spaflow.shared.support.TestJwtKeys;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.SecureRandom;
import java.util.Base64;

public final class TestSecurityProperties {

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final String RATE_LIMIT_HMAC_SECRET = generateKey();

    private TestSecurityProperties() {
    }

    public static void register(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spaflow.security.rate-limit.hmac-secret-base64",
                () -> RATE_LIMIT_HMAC_SECRET
        );

        TestJwtKeys.register(registry);
    }

    private static String generateKey() {

        byte[] key = new byte[32];

        RANDOM.nextBytes(key);

        return Base64.getEncoder()
                .encodeToString(key);
    }
}
